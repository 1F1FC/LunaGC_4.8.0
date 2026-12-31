package emu.grasscutter.game.expedition;

import emu.grasscutter.game.inventory.GameItem;
import java.util.*;
import lombok.Getter;

public class ExpeditionRewardDataList {
    @Getter private int hourTime;
    @Getter private List<ExpeditionRewardData> expeditionRewardData;

    public List<GameItem> getRewards() {
        List<GameItem> rewards = new ArrayList<>();
        if (expeditionRewardData != null) {
            for (var row : expeditionRewardData) {
                if (row == null || row.getMinCount() <= 0 || row.getMaxCount() < row.getMinCount()
                        || !emu.grasscutter.game.inventory.RewardGrant.append(rewards, row.getItemId(),
                                emu.grasscutter.utils.Utils.randomRange(row.getMinCount(), row.getMaxCount())))
                    return List.of();
            }
        }
        return rewards;
    }
}
