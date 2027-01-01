package emu.grasscutter.game.world;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.activity.PhotographActivity48;
import emu.grasscutter.game.activity.PhotographActivity48.Spot;
import emu.grasscutter.game.activity.PhotographActivity48.Target;
import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.entity.GameEntity;
import emu.grasscutter.game.entity.gadget.GadgetWorktop;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.InterOpTypeOuterClass.InterOpType;
import emu.grasscutter.net.proto.InteractTypeOuterClass.InteractType;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.net.proto48.ActivityEntryMessages48;
import emu.grasscutter.server.packet.send.PacketGadgetInteractRsp;
import emu.grasscutter.server.packet.send.PacketGadgetStateNotify;
import emu.grasscutter.server.packet.send.PacketWorktopOptionNotify;
import emu.grasscutter.utils.FileUtils;
import java.nio.file.Files;
import java.util.List;

/** Local solo fallback for the missing scene 3 photograph groups. */
public final class PhotographScene48 {
    private static final int CAMERA_OPERATOR = 70290325;
    private static final int PHOTO_TARGET = 70290346;
    private static final int PREPARE = 190;
    private static final int GEAR_START = 201;
    private static final int CLIENT_INTERRUPT = 2;
    private static final int LEAVE_SCENE = 5;
    private final Scene scene;
    private Worktop worktop;
    private List<GameEntity> targets = List.of();
    private volatile int activeSpot;

    PhotographScene48(Scene scene) {
        this.scene = scene;
    }

    public int activeSpot() {
        return activeSpot;
    }

    // The preset check resolves these non-interactive gadgets by group ID and config ID.
    private static final class PhotoTarget extends EntityGadget {
        PhotoTarget(Scene scene, Spot spot, Target target) {
            super(scene, PHOTO_TARGET, new Position(target.position()), new Position());
            setGroupId(spot.groupId());
            setConfigId(target.configId());
            setLockHP(true);
        }

        @Override
        public boolean isInteractEnabled() {
            return false;
        }
    }

    public final class Worktop extends EntityGadget {
        private final Spot spot;
        private final int schedule;

        private Worktop(Spot spot, int schedule) {
            super(PhotographScene48.this.scene, CAMERA_OPERATOR,
                    new Position(spot.marker().getCenter()), new Position());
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

        private void setTakingPhoto(boolean takingPhoto) {
            var options = (GadgetWorktop) getContent();
            if (takingPhoto) options.removeWorktopOption(PREPARE);
            else options.addWorktopOptions(new int[] {PREPARE});
            setState(takingPhoto ? GEAR_START : 0);
            scene.broadcastPacket(new PacketGadgetStateNotify(this, getState()));
            scene.broadcastPacket(new PacketWorktopOptionNotify(this));
        }

        public boolean select(Player player, int option) {
            synchronized (scene) {
                if (option != PREPARE || !canUse(player)) return false;
                if (activeSpot != 0) return activeSpot == spot.id();
            }
            var data = GameData.getGadgetDataMap().get(PHOTO_TARGET);
            if (data == null || data.getJsonName() == null || spot.targets().isEmpty()) return false;

            // Entity IDs are allocated under the World lock. Recheck after taking Scene again.
            var points = spot.targets().stream()
                    .<GameEntity>map(point -> new PhotoTarget(scene, spot, point)).toList();
            synchronized (scene) {
                if (!canUse(player)) return false;
                if (activeSpot != 0) return activeSpot == spot.id();
                targets = points;
                activeSpot = spot.id();
                setTakingPhoto(true);
                // The client looks up the targets as soon as it opens the preset camera.
                scene.addEntities(targets);
                ActivityEntryMessages48.galleryStarted(player, spot.galleryId());
                player.getActivityManager().sendActivityNavigation();
                Grasscutter.getLogger().info("[Photograph] start pos={} gallery={} targets={}",
                        spot.id(), spot.galleryId(), targets.size());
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
            if (entity != worktop && entity.getGroupId() == spot.groupId()
                    && !targets.contains(entity)) return false;
        }
        return true;
    }

    private record Spawn(Spot spot, int schedule) {}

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

            return new Spawn(spot, schedule);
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
            if (present() && worktop.spot == spawn.spot() && worktop.schedule == spawn.schedule()) {
                if (activeSpot != 0) {
                    var avatar = player.getTeamManager().getCurrentAvatarEntity();
                    if (avatar == null || !avatar.isAlive()
                            || targets.stream().anyMatch(t -> scene.getEntityById(t.getId()) != t || !t.isAlive())
                            || player.getPosition().computeDistance(worktop.getPosition())
                                    > spawn.spot().marker().getRadius()) stop(LEAVE_SCENE);
                }
                return;
            }
        }
        // World allocates entity IDs. Keep the same World -> Scene lock order as logout.
        var candidate = new Worktop(spawn.spot(), spawn.schedule());
        synchronized (scene) {
            var current = nearby(scene.getHost());
            if (worktop != previous || !spawn.equals(current)) return;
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
        scene.removeEntities(targets.stream().filter(t -> scene.getEntityById(t.getId()) == t).toList(),
                VisionType.VISION_TYPE_REMOVE);
        targets = List.of();
        if (present()) worktop.setTakingPhoto(false);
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
