package emu.grasscutter.game.activity;

import static emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.*;
import static emu.grasscutter.net.proto48.FairyTalesToyMessages48.drawReply;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto48.FairyTalesToyMessages48.ToyPacket;
import emu.grasscutter.server.packet.send.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Simulanka capsule machines. Only a successful explicit draw spends Starsail Coins. */
public final class FairyTalesToyDraw48 {
    private static final int ACTIVITY = 2032;
    static final int COIN = 176;
    private static final int PRICE = 5;
    public static final int LIMIT = 30;
    static final List<Integer> OBJECTIVES = List.of(
            12032050, 12032051, 12032052, 12032053, 12032054, 12032055,
            12032301, 12032302, 12032304, 12032305, 12032307, 12032308);

    private FairyTalesToyDraw48() {}

    public static ToyPacket draw(Player player, int area, int count) {
        var pool = FairyTalesToyExchange48.pool(area);
        if (pool.isEmpty() || (count != 1 && count != 5))
            return drawReply(area, count, RET_ITEM_INVALID_USE_COUNT, List.of());

        var manager = player.getActivityManager();
        var scene = player.getScene();
        var boxes = scene == null ? null : scene.getFairyTalesGiftBoxes();
        int schedule = manager == null ? 0 : manager.getCurrentScheduleId();
        if (schedule <= 0 || boxes == null || !boxes.canDraw(player, area, schedule))
            return drawReply(area, count, RET_ACTIVITY_CLOSE, List.of());

        var data = manager.getPlayerActivityDataMap().get(ACTIVITY);
        var inventory = player.getInventory();
        if (data == null || data.getActivityId() != ACTIVITY || inventory == null)
            return drawReply(area, count, RET_FAIL, List.of());

        // Same lock order as ActivityWatcherRewards.claim, which credits this balance.
        synchronized (data) {
            int used = data.getFairyTalesDraws(schedule).getOrDefault(area, 0);
            int cost = count * PRICE;
            if (used < 0 || used > LIMIT - count)
                return drawReply(area, count, RET_ITEM_INVALID_USE_COUNT, List.of());
            if (data.getFairyTalesCoins(schedule).getOrDefault(COIN, 0) < cost)
                return drawReply(area, count, RET_ITEM_COUNT_NOT_ENOUGH, List.of());

            // All 39 configured toys have weight 1. Only merge duplicates for storage.
            var ids = new ArrayList<Integer>(count);
            var totals = new LinkedHashMap<Integer, Integer>();
            for (int i = 0; i < count; i++) {
                int id = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
                ids.add(id);
                totals.merge(id, 1, Integer::sum);
            }
            var items = new ArrayList<GameItem>();
            for (var entry : totals.entrySet()) {
                var item = GameData.getItemDataMap().get(entry.getKey().intValue());
                if (item == null || item.getItemType() != ItemType.ITEM_FURNITURE || item.isUseOnGain())
                    return drawReply(area, count, RET_SVR_ERROR, List.of());
                if (entry.getValue() > item.getInventoryStackLimit())
                    return drawReply(area, count, RET_ITEM_EXCEED_LIMIT, List.of());
                items.add(new GameItem(item, entry.getValue()));
            }

            List<PlayerActivityData.WatcherInfo> changed;
            synchronized (inventory) {
                if (!InventoryCapacity50.canReceive(inventory, items))
                    return drawReply(area, count, RET_ITEM_EXCEED_LIMIT, List.of());
                inventory.addItems(items);
                changed = data.recordToyDraw(schedule, area, ids, cost);
            }
            var coins = data.getFairyTalesCoins(schedule);
            player.sendPacket(new PacketActivityCoinInfoNotify(ACTIVITY, schedule, coins));
            for (var watcher : changed)
                player.sendPacket(new PacketActivityUpdateWatcherNotify(ACTIVITY, watcher));
            player.sendPacket(new PacketActivityInfoNotify(manager.getInfoProtoByActivityId(ACTIVITY)));
            Grasscutter.getLogger().info("[FairyTalesToy] UID {} schedule {} area {} drew {} remaining {} coins {}",
                    player.getUid(), schedule, area, count, LIMIT - used - count, coins.get(COIN));
            return drawReply(area, count, RET_SUCC, ids);
        }
    }
}
