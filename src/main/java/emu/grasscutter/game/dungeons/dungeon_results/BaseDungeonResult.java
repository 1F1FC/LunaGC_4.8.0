package emu.grasscutter.game.dungeons.dungeon_results;

import emu.grasscutter.data.excels.dungeon.DungeonData;
import emu.grasscutter.game.dungeons.DungeonEndStats;
import emu.grasscutter.net.proto.DungeonSettleNotifyOuterClass.DungeonSettleNotify;
import emu.grasscutter.net.proto.ParamListOuterClass.ParamList;
import emu.grasscutter.utils.Utils;
import lombok.Getter;

public class BaseDungeonResult {
    @Getter DungeonData dungeonData;
    @Getter DungeonEndStats dungeonStats;

    public BaseDungeonResult(DungeonData dungeonData, DungeonEndStats dungeonStats) {
        this.dungeonData = dungeonData;
        this.dungeonStats = dungeonStats;
    }

    protected void onProto(DungeonSettleNotify.Builder builder) {}

    public final DungeonSettleNotify.Builder getProto() {
        var success = dungeonStats.getDungeonResult().isSuccess();
        var builder =
                DungeonSettleNotify.newBuilder()
                        .setDungeonId(dungeonData.getId())
                        .setIsSuccess(success)
                        .setCloseTime(getCloseTime())
                        .setResult(success ? 1 : 0);

        // In 4.8 use_time is seconds. The map key identifies the statistic, and the
        // first parameter is its value, not another copy of the type (TIME_COST = 1).
        if (dungeonData.getSettleShows() != null) {
            for (var show : dungeonData.getSettleShows()) {
                int value;
                switch (show) {
                    case SETTLE_SHOW_TIME_COST -> {
                        value = dungeonStats.getTimeTaken();
                        builder.setUseTime(value);
                    }
                    case SETTLE_SHOW_KILL_MONSTER_COUNT -> value = dungeonStats.getKilledMonsters();
                    case SETTLE_SHOW_OPEN_CHEST_COUNT -> value = dungeonStats.getOpenChestCount();
                    case SETTLE_SHOW_BLACKSCREEN -> value = show.getId();
                    default -> {
                        continue;
                    }
                }
                builder.putSettleShow(show.getId(), ParamList.newBuilder().addParamList(value).build());
            }
        }

        onProto(builder);

        return builder;
    }

    public int getCloseTime() {
        return Utils.getCurrentSeconds()
                + switch (dungeonStats.getDungeonResult()) {
                    case COMPLETED -> dungeonData.getSettleCountdownTime();
                    case FAILED -> dungeonData.getFailSettleCountdownTime();
                    case QUIT -> dungeonData.getQuitSettleCountdownTime();
                };
    }

    public enum DungeonEndReason {
        COMPLETED,
        FAILED,
        QUIT;

        public boolean isSuccess() {
            return this == COMPLETED;
        }
    }
}
