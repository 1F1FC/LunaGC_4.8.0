package emu.grasscutter.game.inventory;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.mail.Mail;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.ActionReason;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Resolve the entire configured reward before mutating inventory or claim state. */
public final class RewardGrant {
    private RewardGrant() {}

    public static List<GameItem> resolve(int rewardId) {
        var reward = GameData.getRewardDataMap().get(rewardId);
        if (reward == null
                || reward.getRewardItemList() == null
                || reward.getRewardItemList().isEmpty()) return null;
        var items = new ArrayList<GameItem>();
        for (var entry : reward.getRewardItemList()) {
            if (entry == null || !append(items, entry.getItemId(), entry.getCount())) return null;
        }
        return items;
    }

    /** Hold the same monitor as Inventory.putItem across the capacity check and the grant. */
    public static boolean tryGrant(Inventory inventory, Collection<GameItem> items, ActionReason reason) {
        if (inventory == null || items == null || items.isEmpty()) return false;
        synchronized (inventory) {
            if (!InventoryCapacity50.canReceive(inventory, items)) return false;
            inventory.addItems(items, reason);
            return true;
        }
    }

    /** Completion events cannot be clicked again. Preserve the entire grant in one mail on overflow. */
    public static void deliverCompletion(Player player, List<GameItem> items, ActionReason reason) {
        if (items == null || items.isEmpty()) return;
        if (tryGrant(player.getInventory(), items, reason)) {
            player.save();
            return;
        }
        var mail = new Mail();
        mail.mailContent = new Mail.MailContent(
                reason == ActionReason.DailyTaskHost ? "每日委托奖励" : "任务奖励",
                "背包容量或持有数量已达上限，请腾出空间后领取附件。");
        for (var item : items) {
            mail.itemList.add(new Mail.MailItem(item.getItemId(), item.getCount(), Math.max(1, item.getLevel())));
        }
        player.sendMail(mail);
    }

    /** Keep authored counts until capacity has been checked. Equipment needs one GUID per piece. */
    public static boolean append(List<GameItem> items, int id, int count) {
        var data = GameData.getItemDataMap().get(id);
        if (data == null || data.getItemType() == null || count <= 0) return false;
        if (data.isEquip()) {
            int limit = data.getItemType() == ItemType.ITEM_WEAPON
                    ? emu.grasscutter.config.Configuration.INVENTORY_LIMITS.weapons
                    : emu.grasscutter.config.Configuration.INVENTORY_LIMITS.relics;
            if (count > limit) return false;
            for (int i = 0; i < count; i++) items.add(new GameItem(data, 1));
        } else {
            var item = new GameItem(data, count);
            item.setCount(count);
            items.add(item);
        }
        return true;
    }
}
