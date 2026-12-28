package emu.grasscutter.game.dungeons;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.dungeons.dungeon_results.BaseDungeonResult.DungeonEndReason;
import emu.grasscutter.game.dungeons.dungeon_results.TowerResult;
import emu.grasscutter.server.packet.send.*;

public class TowerDungeonSettleListener implements DungeonSettleListener {
    private boolean settled;

    @Override
    public synchronized void onDungeonSettle(
            DungeonManager dungeonManager, DungeonEndReason endReason) {
        if (settled) return;
        var scene = dungeonManager.getScene();
        if (scene.getPlayers().isEmpty()) return;

        var dungeonData = dungeonManager.getDungeonData();
        if (scene.getLoadedGroups().stream()
                .anyMatch(
                        g -> {
                            var variables = scene.getScriptManager().getVariables(g.id);
                            return variables != null
                                    && variables.containsKey("stage")
                                    && variables.get("stage") == 1;
                        })) {
            return;
        }
        settled = true;

        var towerManager = scene.getPlayers().get(0).getTowerManager();
        var stars = endReason == DungeonEndReason.COMPLETED ? towerManager.getCurLevelStars() : 0;
        int completedFloor = towerManager.getCurrentFloorId();
        int completedLevel = towerManager.getCurrentLevel();

        if (endReason == DungeonEndReason.COMPLETED) {
            // Update star record only when challenge completes successfully.
            towerManager.notifyCurLevelRecordChangeWhenDone(stars);
            scene.broadcastPacket(
                    new PacketTowerFloorRecordChangeNotify(
                            towerManager.getRecordMap().get(towerManager.getCurrentFloorId())));
        }

        var challenge = scene.getChallenge();
        var finishedTime = challenge == null ? 0 : challenge.getFinishedTime();
        var dungeonStats =
                new DungeonEndStats(scene.getKilledMonsterCount(), finishedTime, 0, endReason);
        var result = new TowerResult(dungeonData, dungeonStats, towerManager, challenge, stars);

        // The client dungeon model receives the envelope and forwards its tower
        // oneof to the tower UI. Sending only the nested result bypasses that path.
        scene.broadcastPacket(new PacketDungeonSettleNotify(result));
        Grasscutter.getLogger()
                .info(
                        "[Tower48] settle floor={} level={} reason={} stars={} continue={} nextFloor={}",
                        completedFloor,
                        completedLevel,
                        endReason,
                        stars,
                        result.getTowerLevelEndNotify().getContinueState(),
                        result.getTowerLevelEndNotify().getNextFloorId());
    }
}
