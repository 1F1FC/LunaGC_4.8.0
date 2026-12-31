package emu.grasscutter.game.entity.gadget.chest;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.common.ItemParamData;
import emu.grasscutter.game.entity.gadget.GadgetChest;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.inventory.RewardGrant;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.server.packet.send.PacketGadgetAutoPickDropInfoNotify;
import java.util.*;

public class BossChestInteractHandler implements ChestInteractHandler {
    @Override
    public boolean isTwoStep() {
        return true;
    }

    @Override
    public boolean onInteract(GadgetChest chest, Player player) {
        return this.onInteract(chest, player, false);
    }

    public boolean onInteract(GadgetChest chest, Player player, boolean useCondensedResin) {
        var blossomRewards =
                player
                        .getScene()
                        .getBlossomManager()
                        .onReward(player, chest, useCondensedResin);
        if (blossomRewards != null) {
            if (blossomRewards.isEmpty()) return false;
            // Both reward blossoms count; the shared reward chest does not identify its subtype.
            emu.grasscutter.game.player.InvestigationProgress50.record(player,"TRIGGER_OPEN_BLOSSOM_CHEST",1,1);
            player.sendPacket(new PacketGadgetAutoPickDropInfoNotify(blossomRewards));
            return true;
        }

        var meta = chest.getGadget().getMetaGadget();
        if (meta == null || meta.group == null || meta.group.monsters == null || meta.boss_chest == null)
            return chest.reject(player, Retcode.RET_SVR_ERROR);
        var worldDataManager = chest.getGadget().getScene().getWorld().getServer().getWorldDataSystem();
        var monster = meta.group.monsters.get(meta.boss_chest.monster_config_id);
        var reward = monster == null ? null : worldDataManager.getRewardByBossId(monster.monster_id);

        if (reward == null) {
            var dungeonManager = player.getScene().getDungeonManager();

            if (dungeonManager != null) {
                var result = dungeonManager.claimStatueDrops(
                        player, useCondensedResin, chest.getGadget().getGroupId());
                if (result != Retcode.RET_SUCC) return chest.reject(player, result);
                return true;
            }
            Grasscutter.getLogger()
                    .warn("Missing reward for boss config {}", meta.boss_chest.monster_config_id);
            return chest.reject(player, Retcode.RET_SVR_ERROR);
        }
        if (reward.getPreviewItems() == null) return chest.reject(player, Retcode.RET_SVR_ERROR);
        List<GameItem> rewards = new ArrayList<>();
        for (ItemParamData param : reward.getPreviewItems()) {
            if (!RewardGrant.append(rewards, param.getId(), Math.max(param.getCount(), 1)))
                return chest.reject(player, Retcode.RET_SVR_ERROR);
        }

        if (!chest.claimDrops(player, rewards, false)) return false;
        emu.grasscutter.game.player.InvestigationProgress50.record(player,"TRIGGER_WORLD_BOSS_REWARD",1,1);
        player.sendPacket(new PacketGadgetAutoPickDropInfoNotify(rewards));

        return true;
    }
}
