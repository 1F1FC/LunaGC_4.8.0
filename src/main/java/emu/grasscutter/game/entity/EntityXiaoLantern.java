package emu.grasscutter.game.entity;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.SceneType;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.server.packet.send.PacketSeaLampFlyLampNotify;

public final class EntityXiaoLantern extends EntityGadget {
    public static final int ITEM_ID = 200004;
    public static final int GADGET_ID = 70800017;
    private final int expiresAt;

    private EntityXiaoLantern(Scene scene, Player player, Position pos) {
        super(scene, GADGET_ID, pos, player.getRotation());
        setOwner(player.getTeamManager().getCurrentAvatarEntity());
        // SceneObj_Activity_UseLamp triggers its own flying effect and normally destroys itself.
        expiresAt = scene.getSceneTimeSeconds() + 30;
    }

    public static EntityXiaoLantern spawn(Player player, Position requested) {
        var scene = player.getScene();
        if (scene == null
                || scene.getWorld() == null
                || scene.getSceneType() == SceneType.SCENE_HOME_WORLD
                || scene.getSceneType() == SceneType.SCENE_HOME_ROOM
                || player.getTeamManager() == null
                || player.getTeamManager().getCurrentAvatarEntity() == null) return null;
        var data = GameData.getGadgetDataMap().get(GADGET_ID);
        if (data == null || !"SceneObj_Activity_UseLamp".equals(data.getJsonName())) return null;
        var origin = player.getPosition();
        if (origin == null) return null;
        var pos = requested == null ? origin : requested;
        double distance = origin.computeDistance(pos);
        if (!Double.isFinite(distance) || distance > 10) return null;
        var lantern = new EntityXiaoLantern(scene, player, pos);
        synchronized (scene) {
            if (player.getScene() != scene) return null;
            try {
                scene.addEntity(lantern);
                return lantern;
            } catch (RuntimeException e) {
                // Scene.addEntity inserts before calling creation hooks and serializing the spawn.
                Grasscutter.getLogger().warn("Could not place Xiao Lantern", e);
                lantern.discard();
                return null;
            }
        }
    }

    public void notifyRelease(int param) {
        getScene().broadcastPacket(new PacketSeaLampFlyLampNotify(getPosition(), param));
    }

    public void discard() {
        getScene().removeEntity(this, VisionType.VISION_TYPE_REMOVE);
    }

    @Override
    public void onTick(int sceneTime) {
        if (sceneTime >= expiresAt) {
            discard();
        } else {
            super.onTick(sceneTime);
        }
    }
}
