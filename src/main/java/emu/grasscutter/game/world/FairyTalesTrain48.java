package emu.grasscutter.game.world;

import static emu.grasscutter.net.proto.MotionStateOuterClass.MotionState.*;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto.EntityMoveInfoOuterClass.EntityMoveInfo;
import emu.grasscutter.net.proto.MotionInfoOuterClass.MotionInfo;
import emu.grasscutter.game.entity.gadget.platform.PointArrayRoute;
import emu.grasscutter.game.quest.QuestPoint48;
import emu.grasscutter.game.world.FairyTalesQuestRules48.Target;
import emu.grasscutter.net.proto.PlatformInfoOuterClass.PlatformInfo;
import emu.grasscutter.net.proto.RouteOuterClass.Route;
import emu.grasscutter.net.proto.RoutePointOuterClass.RoutePoint;
import emu.grasscutter.scripts.constants.ScriptGadgetState;
import emu.grasscutter.server.packet.send.PacketGadgetStateNotify;
import emu.grasscutter.server.packet.send.PacketSceneEntityMoveNotify;
import java.util.List;

/** A one-way, scene-time based ride for the missing sea train groups. */
final class FairyTalesTrain48 extends EntityGadget {
    enum Status { MOVING, ARRIVED, CANCELLED }

    private static final int BOARDING_MS = 1500;
    private final Position start, end, offset;
    private int elapsed = -BOARDING_MS;
    private int lastSceneTime;
    private long lastTick;
    private int sequence;
    final Position seat;
    final List<EntityGadget> cars;
    private final Position rearOffset;
    private final int duration;

    FairyTalesTrain48(Scene scene, Target stop, QuestPoint48 terminus) {
        super(scene, stop.rule().movingModel, stop.visual().pos(), stop.visual().rot());
        start = getPosition().clone();
        end = terminus.pos();
        setGroupId(stop.group());
        setConfigId(stop.rule().carriage);
        offset = stop.rule().seat.clone();
        seat = worldPosition(this, offset);
        duration = stop.rule().rideSeconds * 1000;
        setLockHP(true);
        cars = assemble(this, stop);
        rearOffset = new Position(0, 0, stop.rule().rearZ);
        float speed = (float) (start.computeDistance(end) * 1000 / duration);
        for (var car : cars) {
            car.setState(ScriptGadgetState.GearStart);
            var from = car.getPosition().clone();
            var to = car == this ? end : end.clone().add(from.clone().subtract(start));
            var route = Route.newBuilder()
                    .addRoutePoints(RoutePoint.newBuilder().setPosition(from.toProto()).setVelocity(speed))
                    .addRoutePoints(RoutePoint.newBuilder().setPosition(to.toProto()).setVelocity(speed))
                    .build();
            car.setRouteConfig(new PointArrayRoute(getRotation(), false, false, 0) {
                @Override public PlatformInfo.Builder toProto() {
                    return super.toProto().setStartPos(from.toProto()).setRoute(route);
                }
            });
        }
    }

    static List<EntityGadget> assemble(EntityGadget lead, Target stop) {
        int model = stop.rule().rearModel;
        var data = GameData.getGadgetDataMap().get(model);
        if (data == null || data.getJsonName() == null) return List.of(lead);
        var hitch = worldPosition(lead, new Position(0, 0, stop.rule().rearZ));
        var rear = new EntityGadget(lead.getScene(), model, hitch, lead.getRotation()) {
            @Override public boolean isInteractEnabled() { return false; }
        };
        rear.setGroupId(stop.group());
        rear.setConfigId(stop.rule().carriage + 1);
        rear.setLockHP(true);
        return List.of(lead, rear);
    }

    @Override public boolean isInteractEnabled() { return false; }

    static Position worldPosition(EntityGadget train, Position offset) {
        double heading = Math.toRadians(train.getRotation().getY());
        float sin = (float) Math.sin(heading), cos = (float) Math.cos(heading);
        return train.getPosition().clone()
                .addX(offset.getX() * cos + offset.getZ() * sin)
                .addY(offset.getY())
                .addZ(offset.getZ() * cos - offset.getX() * sin);
    }

    // When a save is reloaded at sea the old platform no longer exists.
    // Offer reboarding only near this segment, never across the rest of scene 100.
    static boolean onRoute(Target stop, Position point) {
        var end = QuestPoint48.parse(stop.visual().scene(), stop.rule().railEnd);
        if (end == null) return false;
        return alongTrack(stop.visual().pos(), end.pos(), point);
    }

    private static boolean alongTrack(Position a, Position b, Position point) {
        float dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ();
        float fraction = ((point.getX() - a.getX()) * dx + (point.getZ() - a.getZ()) * dz)
                / (dx * dx + dz * dz);
        if (!(fraction > 0 && fraction <= 1.1f && a.computeDistance(point) > 18)) return false;
        return a.clone().addX(dx * fraction).addZ(dz * fraction).computeDistance(point) <= 14;
    }

    void depart() {
        resetClock();
        for (var car : cars) {
            car.getRouteConfig().startRoute(getScene());
            car.getRouteConfig().setStartSceneTime(lastSceneTime + BOARDING_MS);
        }
    }

    boolean inMotion() {
        return elapsed > 0;
    }

    void resetClock() {
        lastSceneTime = getScene().getSceneTime();
        lastTick = System.nanoTime();
    }

    private void advanceClock() {
        int previousTime = lastSceneTime;
        long previousTick = lastTick;
        resetClock();
        int dt = lastSceneTime - previousTime;
        // Clock locking or setting the time of day must never end a ride.
        if (getWorld().isTimeLocked() || dt < 0 || dt > 3000)
            dt = (int) Math.min(2000, (lastTick - previousTick) / 1_000_000L);
        elapsed = Math.min(duration, elapsed + dt);
    }

    private void sendMotion(Player player, GameEntity entity, MotionInfo.Builder motion) {
        int seq = Math.max(sequence, entity.getLastMoveReliableSeq()) + 1;
        sequence = seq;
        player.sendPacket(new PacketSceneEntityMoveNotify(EntityMoveInfo.newBuilder()
                .setEntityId(entity.getId()).setReliableSeq(seq).setIsReliable(true)
                .setSceneTime(lastSceneTime).setMotionInfo(motion.setSceneTime(lastSceneTime)).build()));
    }

    // The client can report the same world position for multiple ticks on a moving platform.
    // Keep the local reference valid even when its world-space report is stale.
    void syncAvatar(Player player, boolean arriving) {
        var avatar = player.getTeamManager().getCurrentAvatarEntity();
        var pos = worldPosition(this, offset);
        player.getPosition().set(pos);
        var motion = MotionInfo.newBuilder().setPos(pos.toProto()).setRot(player.getRotation().toProto())
                .setState(MOTION_STATE_STANDBY);
        if (!arriving) motion.setRefId(getId()).setRefPos(offset.toProto());
        sendMotion(player, avatar, motion);
    }

    Status update(Player player, List<GameEntity> fixtures) {
        var passenger = player.getPosition();
        // Distinguish a stale reading on this route from a move away from the train.
        if (!(getPosition().computeDistance(passenger) <= 45
                || seat.computeDistance(passenger) <= 20
                || alongTrack(start, end, passenger))) return Status.CANCELLED;
        advanceClock();
        float t = Math.max(0f, (float) elapsed / duration);
        getPosition().set(start.getX() + (end.getX() - start.getX()) * t,
                start.getY() + (end.getY() - start.getY()) * t,
                start.getZ() + (end.getZ() - start.getZ()) * t);
        boolean arrived = elapsed == duration;
        if (arrived) getPosition().set(end);
        // Both routes share a clock. Correct both platforms when the scene clock is frozen.
        for (var car : cars) {
            if (car != this) car.getPosition().set(worldPosition(this, rearOffset));
            if (getWorld().isTimeLocked() || arrived) {
                sendMotion(player, car, MotionInfo.newBuilder().setPos(car.getPosition().toProto())
                        .setRot(car.getRotation().toProto())
                        .setState(arrived ? MOTION_STATE_STANDBY : MOTION_STATE_FOLLOW_ROUTE));
            }
        }
        syncAvatar(player, arrived);
        for (var fixture : fixtures) {
            if (fixture instanceof EntityNPC npc)
                sendMotion(player, npc, npc.toProto().getMotionInfo().toBuilder());
        }
        if (!arrived) return Status.MOVING;
        for (var car : cars) {
            car.getRouteConfig().stopRoute(getScene());
            car.setRouteConfig(null);
            car.setState(ScriptGadgetState.Default);
            player.sendPacket(new PacketGadgetStateNotify(car, car.getState()));
        }
        return Status.ARRIVED;
    }
}
