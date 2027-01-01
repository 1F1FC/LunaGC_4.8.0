package emu.grasscutter.game.world;

import emu.grasscutter.game.entity.EntityAvatar;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.utils.FileUtils;
import java.nio.file.Files;

/** Shared checks for sandbox replacements of missing scene 100 activity groups. */
final class FairyTalesScene48 {
    private FairyTalesScene48() {}

    static boolean soloHost(Scene scene, Player player) {
        return scene.getId() == 100
                && player != null
                && player.getScene() == scene
                && scene.getHost() == player
                && scene.getPlayerCount() == 1
                && scene.getPlayers().contains(player)
                && !player.isInMultiplayer()
                && player.getSceneLoadState() == Player.SceneLoadState.LOADED
                && player.getActivityManager() != null;
    }

    static boolean missingGroup(Scene scene, int groupId) {
        return scene.getScriptManager().getGroupInstanceById(groupId) == null
                && !Files.exists(FileUtils.getScriptPath("Scene/100/scene100_group" + groupId + ".lua"));
    }

    static boolean grounded(EntityAvatar avatar) {
        if (avatar == null || avatar.getMotionState() == null) return false;
        return switch (avatar.getMotionState()) {
            case MOTION_STATE_STANDBY,
                    MOTION_STATE_STANDBY_MOVE,
                    MOTION_STATE_WALK,
                    MOTION_STATE_RUN,
                    MOTION_STATE_DASH,
                    MOTION_STATE_FALL_ON_GROUND -> true;
            default -> false;
        };
    }

    static double horizontal(Position a, Position b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }
}
