package emu.grasscutter.game.world;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.activity.PhotographActivity48;
import emu.grasscutter.game.activity.PhotographActivity48.Spot;
import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.entity.gadget.GadgetWorktop;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.InterOpTypeOuterClass.InterOpType;
import emu.grasscutter.net.proto.InteractTypeOuterClass.InteractType;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.net.proto48.ActivityEntryMessages48;
import emu.grasscutter.server.packet.send.PacketGadgetInteractRsp;
import emu.grasscutter.utils.FileUtils;
import java.nio.file.Files;

/** Local solo fallback for the missing scene 3 photograph groups. */
public final class PhotographScene48 {
    private static final int CAMERA_OPERATOR = 70290325;
    private static final int PREPARE = 190;
    private static final int CLIENT_INTERRUPT = 2;
    private static final int LEAVE_SCENE = 5;
    private final Scene scene;
    private Worktop worktop;
    private volatile int activeSpot;

    PhotographScene48(Scene scene) {
        this.scene = scene;
    }

    public int activeSpot() {
        return activeSpot;
    }

    public final class Worktop extends EntityGadget {
        private final Spot spot;
        private final int schedule;

        private Worktop(Spot spot, int schedule, Position position) {
            super(PhotographScene48.this.scene, CAMERA_OPERATOR, position, new Position());
            this.spot = spot;
            this.schedule = schedule;
            setGroupId(spot.groupId());
            setConfigId(spot.configId());
            setLockHP(true);
            buildContent();
            ((GadgetWorktop) getContent()).addWorktopOptions(new int[] {PREPARE});
        }

        @Override
        public void onInteract(Player player, GadgetInteractReq request) {
            synchronized (scene) {
                if (request.getGadgetEntityId() != getId()
                        || (request.getGadgetId() != 0 && request.getGadgetId() != CAMERA_OPERATOR)
                        || request.getOpType() == InterOpType.UNRECOGNIZED || !canUse(player)) {
                    player.sendPacket(new PacketGadgetInteractRsp());
                    return;
                }
                player.sendPacket(new PacketGadgetInteractRsp(
                        this, InteractType.INTERACT_TYPE_NONE, request.getOpType()));
            }
        }

        private boolean canUse(Player player) {
            if (this != worktop || !present() || !isInteractEnabled() || !solo(player)
                    || !(player.getPosition().computeDistance(getPosition()) <= 5)
                    || !missingGroup(spot) || player.getActivityManager().openPhotoSchedule(spot) != schedule)
                return false;
            var avatar = player.getTeamManager().getCurrentAvatarEntity();
            return avatar != null && avatar.isAlive() && scene.getEntities().get(avatar.getId()) == avatar;
        }

        public boolean select(Player player, int option) {
            synchronized (scene) {
                if (option != PREPARE || !canUse(player)) return false;
                if (activeSpot != 0) return activeSpot == spot.id();
                activeSpot = spot.id();
                ActivityEntryMessages48.galleryStarted(player, spot.galleryId());
                player.getActivityManager().sendActivityNavigation();
                Grasscutter.getLogger().info("[Photograph] start pos={} gallery={}", spot.id(), spot.galleryId());
                return true;
            }
        }
    }

    private boolean solo(Player player) {
        return player != null && player == scene.getHost() && player.getScene() == scene
                && scene.getPlayerCount() == 1 && scene.getPlayers().contains(player)
                && !player.isInMultiplayer() && player.getSceneLoadState() == Player.SceneLoadState.LOADED
                && player.getActivityManager() != null && Float.isFinite(player.getPosition().getY());
    }

    private boolean present() {
        return worktop != null && worktop.isAlive() && scene.getEntities().get(worktop.getId()) == worktop;
    }

    private boolean missingGroup(Spot spot) {
        if (scene.getScriptManager().getGroupInstanceById(spot.groupId()) != null
                || Files.exists(FileUtils.getScriptPath("Scene/3/scene3_group" + spot.groupId() + ".lua"))) {
            return false;
        }
        for (var entity : scene.getEntities().values()) {
            if (entity != worktop && entity.getGroupId() == spot.groupId()) return false;
        }
        return true;
    }

    private record Spawn(Spot spot, int schedule, Position position) {}

    private Spawn nearby(Player player) {
        if (!solo(player)) return null;
        var here = player.getPosition();
        for (var spot : PhotographActivity48.spots()) {
            var center = spot.marker().getCenter();
            double distance = Math.hypot(here.getX() - center.getX(), here.getZ() - center.getZ());
            boolean same = present() && worktop.spot == spot;
            if (!(distance <= (same ? 70 : 50))) continue;
            int schedule = player.getActivityManager().openPhotoSchedule(spot);
            var data = GameData.getGadgetDataMap().get(CAMERA_OPERATOR);
            if (schedule <= 0 || data == null || data.getJsonName() == null || !data.isInteractive()
                    || data.getType() == null || !"Worktop".equals(data.getType().name())
                    || !missingGroup(spot)) return null;

            // Map coordinates give an approximate height. Near the marker, use the local
            // ground level without following the avatar horizontally or while airborne.
            var position = new Position(center);
            if (same && worktop.schedule == schedule) position.setY(worktop.getPosition().getY());
            if (activeSpot == 0 && distance <= 4 && Math.abs(here.getY() - position.getY()) > 1.5
                    && FairyTalesScene48.grounded(player.getTeamManager().getCurrentAvatarEntity())) {
                position.setY(here.getY());
            }
            return new Spawn(spot, schedule, position);
        }
        return null;
    }

    void tick() {
        Spawn spawn;
        Worktop previous;
        synchronized (scene) {
            var player = scene.getHost();
            spawn = nearby(player);
            if (spawn == null) {
                clear();
                return;
            }
            previous = worktop;
            if (present() && worktop.spot == spawn.spot() && worktop.schedule == spawn.schedule()
                    && worktop.getPosition().getY() == spawn.position().getY()) {
                if (activeSpot != 0) {
                    var avatar = player.getTeamManager().getCurrentAvatarEntity();
                    if (avatar == null || !avatar.isAlive()
                            || player.getPosition().computeDistance(worktop.getPosition())
                                    > spawn.spot().marker().getRadius()) stop(LEAVE_SCENE);
                }
                return;
            }
        }
        // World allocates entity IDs. Keep the same World -> Scene lock order as logout.
        var candidate = new Worktop(spawn.spot(), spawn.schedule(), spawn.position());
        synchronized (scene) {
            var current = nearby(scene.getHost());
            if (worktop != previous || current == null || current.spot() != spawn.spot()
                    || current.schedule() != spawn.schedule()
                    || current.position().getY() != spawn.position().getY()) return;
            clear();
            worktop = candidate;
            scene.addEntity(candidate);
            Grasscutter.getLogger().info("[Photograph] spawn pos={} group={} config={} entity={} at={}",
                    spawn.spot().id(), candidate.getGroupId(), candidate.getConfigId(),
                    candidate.getId(), candidate.getPosition());
        }
    }

    /** The gallery can end from the camera UI without leaving the worktop or its region. */
    public void interrupt(Player player, int galleryId) {
        synchronized (scene) {
            if (player != scene.getHost() || player.getScene() != scene || worktop == null
                    || activeSpot != worktop.spot.id() || galleryId != worktop.spot.galleryId()) return;
            stop(CLIENT_INTERRUPT);
        }
    }

    private void stop(int reason) {
        if (activeSpot == 0) return;
        activeSpot = 0;
        var player = scene.getHost();
        if (player != null && player.getScene() == scene) {
            int galleryId = worktop.spot.galleryId();
            ActivityEntryMessages48.galleryStopped(player, galleryId, reason);
            Grasscutter.getLogger().info("[Photograph] stop pos={} gallery={} reason={}",
                    worktop.spot.id(), galleryId, reason);
            if (player.getActivityManager() != null) player.getActivityManager().sendActivityNavigation();
        }
    }

    void clear() {
        stop(LEAVE_SCENE);
        if (worktop != null && scene.getEntities().get(worktop.getId()) == worktop) {
            scene.removeEntity(worktop, VisionType.VISION_TYPE_REMOVE);
        }
        worktop = null;
    }
}
