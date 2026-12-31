package emu.grasscutter.game.world;

import com.google.gson.Gson;
import dev.morphia.annotations.Entity;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.inventory.InventoryCapacity50;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.utils.FileUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.time.YearMonth;
import java.util.*;

/** Account progress survives replacement of the active lineup and completion of the last act. */
@Entity
public class RoleCombatRewards48 {
    // Schedule 4, reward group 1. Acts 3, 6 and 8 use the boss rows in RewardExcelConfigData.
    private static final List<Integer> SEASON =
            List.of(700101, 700102, 700111, 700103, 700104, 700112, 700105, 700113);
    private static final List<Integer> FIRST =
            List.of(700001, 700002, 700011, 700003, 700004, 700012, 700005, 700013);

    private String period;
    private int seasonBest;
    private int best;
    private Set<Integer> seasonClaimed = new HashSet<>();
    private Set<Integer> firstClaimed = new HashSet<>();

    public record Snapshot(
            int seasonBest, int best, List<Integer> seasonClaimed, List<Integer> firstClaimed) {}

    public synchronized Snapshot snapshot(YearMonth month) {
        boolean current = month.toString().equals(period);
        return new Snapshot(
                current ? seasonBest : 0,
                best,
                current ? seasonClaimed.stream().sorted().toList() : List.of(),
                firstClaimed.stream().sorted().toList());
    }

    public synchronized void recordClear(YearMonth month, int act) {
        if (act < 1 || act > SEASON.size()) return;
        best = Math.max(best, act);
        if (period == null || month.toString().compareTo(period) > 0) {
            period = month.toString();
            seasonBest = 0;
            seasonClaimed = new HashSet<>();
        }
        if (month.toString().equals(period)) seasonBest = Math.max(seasonBest, act);
    }

    private static class LegacyClear {
        String period;
        int act;
    }

    /** Optional local recovery for completed v129 runs, which were erased on leaving the arena. */
    public synchronized void restoreLegacy(Player player, YearMonth now) {
        if (period != null || player.getUid() <= 0) return;
        var file = FileUtils.getDataUserPath("role-combat-v129/" + player.getUid() + ".json");
        if (!Files.isRegularFile(file)) return;
        try {
            var clear = new Gson().fromJson(Files.readString(file), LegacyClear.class);
            if (clear == null || clear.period == null)
                throw new IllegalArgumentException("Missing clear");
            var month = YearMonth.parse(clear.period);
            if (month.isAfter(now) || clear.act < 1 || clear.act > SEASON.size()) {
                throw new IllegalArgumentException("Invalid period or act");
            }
            recordClear(month, clear.act);
            Grasscutter.getLogger()
                    .info(
                            "[RoleCombat] Restored v129 clear uid={}, period={}, act={}",
                            player.getUid(),
                            month,
                            clear.act);
        } catch (IOException | RuntimeException e) {
            Grasscutter.getLogger().warn("[RoleCombat] Cannot read legacy clear {}", file, e);
        }
    }

    public record Claim(int result, List<Integer> acts) {
        private static Claim error(Retcode code) {
            return new Claim(code.getNumber(), List.of());
        }
    }

    /** Validate the entire batch and grant each earned act at most once per track. */
    public synchronized Claim claim(
            Player player, YearMonth month, boolean first, List<Integer> requested) {
        var table = first ? FIRST : SEASON;
        int max = first ? best : month.toString().equals(period) ? seasonBest : 0;
        var claimed = first ? firstClaimed : seasonClaimed;
        var acts = new LinkedHashSet<>(requested);
        if (acts.isEmpty() || acts.stream().anyMatch(a -> a < 1 || a > max || a > table.size()))
            return Claim.error(Retcode.RET_FAIL);
        acts.removeAll(claimed);
        if (acts.isEmpty()) return Claim.error(Retcode.RET_FAIL);

        var totals = new LinkedHashMap<Integer, Integer>();
        for (int act : acts) {
            var reward = GameData.getRewardDataMap().get(table.get(act - 1).intValue());
            if (reward == null
                    || reward.getRewardItemList() == null
                    || reward.getRewardItemList().isEmpty()) return Claim.error(Retcode.RET_SVR_ERROR);
            for (var item : reward.getRewardItemList()) {
                if (item.getCount() <= 0 || !GameData.getItemDataMap().containsKey(item.getId()))
                    return Claim.error(Retcode.RET_SVR_ERROR);
                try {
                    totals.merge(item.getId(), item.getCount(), Math::addExact);
                } catch (ArithmeticException e) {
                    return Claim.error(Retcode.RET_SVR_ERROR);
                }
            }
        }
        var items = new ArrayList<GameItem>();
        for (var entry : totals.entrySet()) {
            var item = new GameItem(entry.getKey(), entry.getValue());
            // GameItem clamps some stack sizes in its constructor.
            if (item.getCount() != entry.getValue()) return Claim.error(Retcode.RET_ITEM_EXCEED_LIMIT);
            items.add(item);
        }
        var inventory = player.getInventory();
        synchronized (inventory) {
            if ((long) player.getPrimogems() + totals.getOrDefault(201, 0) > Integer.MAX_VALUE
                    || (long) player.getMora() + totals.getOrDefault(202, 0) > Integer.MAX_VALUE
                    || !InventoryCapacity50.canReceive(inventory, items))
                return Claim.error(Retcode.RET_ITEM_EXCEED_LIMIT);
            inventory.addItems(
                    items, first ? ActionReason.RoleCombatOneoffReward : ActionReason.RoleCombatReward);
            // Inventory history can queue asynchronous saves while we are still granting items.
            // Publish a replacement set so a save never iterates a mutating collection.
            var updated = new HashSet<>(claimed);
            updated.addAll(acts);
            if (first) firstClaimed = updated;
            else seasonClaimed = updated;
            player.save();
        }
        return new Claim(0, List.copyOf(acts));
    }
}
