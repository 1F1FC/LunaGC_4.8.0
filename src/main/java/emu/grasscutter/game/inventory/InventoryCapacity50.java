package emu.grasscutter.game.inventory;

import emu.grasscutter.game.props.PlayerProperty;
import java.util.*;

/** Validate a complete grant against the same storage used by Inventory.putItem. */
public final class InventoryCapacity50 {
    private InventoryCapacity50() {}

    private static PlayerProperty currency(int id) {
        return switch (id) {
            case 106 -> PlayerProperty.PROP_PLAYER_RESIN;
            case 107 -> PlayerProperty.PROP_PLAYER_LEGENDARY_KEY;
            case 201 -> PlayerProperty.PROP_PLAYER_HCOIN;
            case 202 -> PlayerProperty.PROP_PLAYER_SCOIN;
            case 203 -> PlayerProperty.PROP_PLAYER_MCOIN;
            case 204 -> PlayerProperty.PROP_PLAYER_HOME_COIN;
            default -> null;
        };
    }

    public static boolean canReceive(Inventory inventory, Collection<GameItem> items) {
        if (inventory == null || items == null) return false;
        var counts = new HashMap<Integer, Long>();
        var slots = new HashMap<InventoryTab, Long>();
        for (var item : items) {
            if (item == null || item.getItemData() == null || item.getCount() <= 0) return false;
            var data = item.getItemData();
            int id = item.getItemId();
            long count = counts.merge(id, (long) item.getCount(), Long::sum);
            if (count > Integer.MAX_VALUE) return false;
            if (data.isUseOnGain()) continue;
            var type = item.getItemType();
            if (type == ItemType.ITEM_VIRTUAL) {
                var property = currency(id);
                if (property != null) {
                    var player = inventory.getPlayer();
                    if (id == 106 && !emu.grasscutter.config.Configuration.GAME_OPTIONS.resinOptions.resinUsage)
                        return false;
                    var values = player.getProperties();
                    int current = values == null ? 0 : values.getOrDefault(property.getId(), 0);
                    if (current + count > property.getMax()) return false;
                    continue;
                }
                if (id == 121 && inventory.getPlayer().getHome() == null) return false;
                if (id == 101 || id == 102 || id == 105 || id == 121) continue;
                // Other virtual items (including theatre medals) occupy a material stack.
                type = ItemType.ITEM_MATERIAL;
            }
            var tab = inventory.getInventoryTab(type);
            if (tab == null) return false;
            if (type == ItemType.ITEM_WEAPON || type == ItemType.ITEM_RELIQUARY) {
                slots.merge(tab, (long) item.getCount(), Long::sum);
            } else {
                if (count + tab.getItemCountById(id) > data.getInventoryStackLimit()) return false;
                if (count == item.getCount() && tab.getItemById(id) == null)
                    slots.merge(tab, 1L, Long::sum);
            }
        }
        return slots.entrySet().stream().allMatch(entry ->
                entry.getKey().getSize() + entry.getValue() <= entry.getKey().getMaxCapacity());
    }
}
