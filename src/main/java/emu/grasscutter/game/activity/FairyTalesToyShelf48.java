package emu.grasscutter.game.activity;

import com.google.protobuf.InvalidProtocolBufferException;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto.CustomGadgetTreeInfoOuterClass.CustomGadgetTreeInfo;
import emu.grasscutter.server.packet.send.PacketActivityUpdateWatcherNotify;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

/** The shelf is the implicit root. Each serialized child represents one occupied booth. */
public final class FairyTalesToyShelf48 {
    private static final int ACTIVITY = 2032;
    private static final int SLOTS = 8;

    private FairyTalesToyShelf48() {}

    public static CustomGadgetTreeInfo load(Player host, int schedule, int area) {
        var data = host.getActivityManager().getPlayerActivityDataMap().get(ACTIVITY);
        var bytes = data == null ? null : data.getFairyTalesShelf(schedule, area);
        if (bytes != null) {
            try {
                var tree = CustomGadgetTreeInfo.parseFrom(bytes);
                if (requiredItems(area, tree) != null) return tree;
            } catch (InvalidProtocolBufferException ignored) {
                // A damaged layout must not prevent either interactable from spawning.
            }
            Grasscutter.getLogger().warn("[FairyTalesToy] Invalid stored shelf for UID {} area {}", host.getUid(), area);
        }
        return CustomGadgetTreeInfo.getDefaultInstance();
    }

    private static Map<Integer, Integer> requiredItems(int area, CustomGadgetTreeInfo tree) {
        var pool = FairyTalesToyExchange48.pool(area);
        if (pool.isEmpty() || tree == null || tree.getNodeListCount() > SLOTS
                || !tree.getUnknownFields().asMap().isEmpty()) return null;
        var slots = new HashSet<String>();
        var amounts = new HashMap<Integer, Integer>();
        String prefix = "Booth" + area;
        for (var node : tree.getNodeListList()) {
            var slot = node.getSlotIdentifier();
            // CusmtomGadgetConfigId: parts 10120..10158 map to furniture 374740..374778.
            int part = node.getConfigId();
            if (part < 10120 || part > 10158 || node.getParentIndex() != -1
                    || !node.getUnknownFields().asMap().isEmpty() || node.getParamListCount() > 8
                    || slot.length() != prefix.length() + 1 || !slot.startsWith(prefix)
                    || slot.charAt(prefix.length()) < '1' || slot.charAt(prefix.length()) > '8'
                    || !slots.add(slot)) return null;
            int item = 374740 + (part - 10120);
            if (!pool.contains(item)) return null;
            amounts.merge(item, 1, Integer::sum);
        }
        return amounts;
    }

    public static boolean save(Player host, int schedule, int area, CustomGadgetTreeInfo tree) {
        var amounts = requiredItems(area, tree);
        var manager = host.getActivityManager();
        var data = manager.getPlayerActivityDataMap().get(ACTIVITY);
        var inventory = host.getInventory();
        if (amounts == null || data == null || data.getActivityId() != ACTIVITY || inventory == null
                || schedule <= 0 || schedule != manager.getCurrentScheduleId()) return false;

        PlayerActivityData.WatcherInfo changed;
        synchronized (data) {
            synchronized (inventory) {
                for (var entry : amounts.entrySet()) {
                    var item = inventory.getItemById(entry.getKey());
                    if (item == null || item.getCount() < entry.getValue()) return false;
                }
                changed = data.recordShelf(schedule, area, tree.toByteArray(), tree.getNodeListCount());
            }
        }
        if (changed != null) host.sendPacket(new PacketActivityUpdateWatcherNotify(ACTIVITY, changed));
        return true;
    }
}
