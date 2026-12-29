package emu.grasscutter.game.dungeons;

import emu.grasscutter.game.dungeons.dungeon_results.BaseDungeonResult;
import emu.grasscutter.server.packet.send.PacketDungeonSettleNotify;

public class BasicDungeonSettleListener implements DungeonSettleListener {

    @Override
    public void onDungeonSettle(
            DungeonManager dungeonManager, BaseDungeonResult.DungeonEndReason endReason) {
        var scene = dungeonManager.getScene();
        var dungeonData = dungeonManager.getDungeonData();
        // A material domain has one timed encounter. Exclude the walk to the key, failed
        // attempts and any delay while the Lua settlement event is running.
        var challenge = scene.getChallenge();
        int time =
                DailyDungeonCompatibility.isMaterialDomain(dungeonData)
                                && challenge != null
                                && challenge.isSuccess()
                                && endReason.isSuccess()
                        ? challenge.getFinishedTime()
                        : scene.getSceneTimeSeconds() - dungeonManager.getStartSceneTime();
        time = Math.max(0, time);
        DungeonEndStats stats = new DungeonEndStats(scene.getKilledMonsterCount(), time, 0, endReason);

        scene.broadcastPacket(new PacketDungeonSettleNotify(new BaseDungeonResult(dungeonData, stats)));
    }
}
