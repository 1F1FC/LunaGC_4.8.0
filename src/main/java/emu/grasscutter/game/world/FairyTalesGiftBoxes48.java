package emu.grasscutter.game.world;

import static emu.grasscutter.game.world.FairyTalesScene48.*;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.InterOpTypeOuterClass.InterOpType;
import emu.grasscutter.net.proto.InteractTypeOuterClass.InteractType;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.net.proto48.ActivityDetails48.GiftBox;
import emu.grasscutter.server.packet.send.PacketGadgetInteractRsp;

/** The three capsule machines are far enough apart that only one can be in range in solo play. */
public final class FairyTalesGiftBoxes48 {
    private static final int SPAWN_RANGE = 50;
    private static final int REMOVE_RANGE = 70;
    private final Scene scene;
    private Box box;

    FairyTalesGiftBoxes48(Scene scene) {
        this.scene = scene;
    }

    public final class Box extends EntityGadget {
        private final GiftBox area;
        private final int schedule;
        private boolean calibrated;

        private Box(GiftBox area, int schedule, Position pos, boolean calibrated) {
            super(FairyTalesGiftBoxes48.this.scene, area.gadgetId(), pos);
            this.area = area;
            this.schedule = schedule;
            this.calibrated = calibrated;
            setGroupId(area.groupId());
            setConfigId(area.configId());
            setLockHP(true);
        }

        // The 4.8 client opens the area's side page through the gadget's own UI configuration.
        // A normal interact request must never treat this machine as a pickup or consume a coin.
        @Override
        public void onInteract(Player player, GadgetInteractReq request) {
            synchronized (scene) {
                if (box != this || !canDraw(player, area.levelId(), schedule)
                        || request.getOpType() == InterOpType.UNRECOGNIZED
                        || request.getGadgetEntityId() != getId()
                        || (request.getGadgetId() != 0 && request.getGadgetId() != getGadgetId())) {
                    player.sendPacket(new PacketGadgetInteractRsp());
                    return;
                }
                player.sendPacket(new PacketGadgetInteractRsp(
                        this, InteractType.INTERACT_TYPE_NONE, request.getOpType()));
            }
        }
    }

    /** The draw request carries an area ID, but no entity ID or schedule. */
    public boolean canDraw(Player player, int areaId, int schedule) {
        synchronized (scene) {
            return present() && box.isInteractEnabled() && box.area.levelId() == areaId
                    && box.schedule == schedule && nearby(player) == box.area
                    && player.getActivityManager().getCurrentScheduleId() == schedule
                    && player.getPosition().computeDistance(box.getPosition()) <= 5
                    && liveAvatar(player);
        }
    }

    private boolean liveAvatar(Player player) {
        var avatar = player.getTeamManager().getCurrentAvatarEntity();
        return avatar != null && avatar.isAlive() && scene.getEntities().get(avatar.getId()) == avatar;
    }

    private boolean present() {
        return box != null && box.isAlive() && scene.getEntities().get(box.getId()) == box;
    }

    private GiftBox nearby(Player player) {
        if (!soloHost(scene, player) || !Float.isFinite(player.getPosition().getY())) return null;
        for (var area : player.getActivityManager().getOpenGiftBoxes()) {
            var center = area.center();
            int range = present() && box.area == area ? REMOVE_RANGE : SPAWN_RANGE;
            if (!(horizontal(player.getPosition(), center) <= range)) continue;
            var data = GameData.getGadgetDataMap().get(area.gadgetId());
            if (data == null || data.getJsonName() == null || !data.isInteractive()
                    || !missingGroup(scene, area.groupId())) continue;
            for (var entity : scene.getEntities().values()) {
                if (entity == box) continue;
                if (entity.getGroupId() == area.groupId()
                        || (entity instanceof EntityGadget gadget && gadget.getGadgetId() == area.gadgetId()
                                && horizontal(gadget.getPosition(), center) <= 10)) return null;
            }
            return area;
        }
        return null;
    }

    void tick() {
        GiftBox area;
        Box previous;
        int schedule;
        Position pos;
        boolean calibrate;
        Player host;
        synchronized (scene) {
            host = scene.getHost();
            area = nearby(host);
            if (area == null) {
                clear();
                return;
            }
            previous = box;
            schedule = host.getActivityManager().getCurrentScheduleId();
            pos = area.center();
            // Map markers have approximate heights. Sample only at the machine, never while
            // gliding or climbing. Keep X/Z fixed and do not follow the player up the machine.
            calibrate = horizontal(host.getPosition(), pos) <= 4
                    && liveAvatar(host) && grounded(host.getTeamManager().getCurrentAvatarEntity());
            if (present() && box.area == area && box.schedule == schedule) {
                if (box.calibrated || !calibrate) return;
                if (Math.abs(box.getPosition().getY() - host.getPosition().getY()) < 1) {
                    box.calibrated = true;
                    return;
                }
            }
            if (calibrate) pos.setY(host.getPosition().getY());
        }

        // World allocates entity IDs. Logout locks World before Scene, so allocate outside Scene.
        var candidate = new Box(area, schedule, pos, calibrate);
        synchronized (scene) {
            if (box != previous || nearby(host) != area
                    || schedule != host.getActivityManager().getCurrentScheduleId()) return;
            clear();
            box = candidate;
            scene.addEntity(box);
            Grasscutter.getLogger().info(
                    "[FairyTalesGiftBox] spawned area={} group={} gadget={} entity={} pos={}",
                    area.levelId(), area.groupId(), area.gadgetId(), box.getId(), pos);
        }
    }

    // Called with the scene lock, including transfers and logout.
    void clear() {
        var old = box;
        box = null;
        if (old != null && scene.getEntities().get(old.getId()) == old)
            scene.removeEntity(old, VisionType.VISION_TYPE_REMOVE);
    }
}
