package emu.grasscutter.server.packet.send;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

import com.google.protobuf.CodedOutputStream;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.inventory.ItemType;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.ItemUseOp;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ItemOuterClass.Item;
import emu.grasscutter.net.proto.PlayerStoreNotifyOuterClass.PlayerStoreNotify;
import emu.grasscutter.net.proto.StoreTypeOuterClass.StoreType;
import emu.grasscutter.net.proto48.RedPointMessages48;
import java.util.*;

public class PacketPlayerStoreNotify extends BasePacket {
    // KCP rejects messages requiring more than 255 fragments. Leave ample room for
    // the packet header and stay below the client's receive window as well.
    private static final int BATCH_BYTES = 32 * 1024;

    public PacketPlayerStoreNotify(Player player) {
        this(player.getInventory());
    }

    private PacketPlayerStoreNotify(Iterable<GameItem> items) {
        super(PacketOpcodes.PlayerStoreNotify);

        this.buildHeader(2);

        PlayerStoreNotify.Builder p =
                PlayerStoreNotify.newBuilder()
                        .setStoreType(StoreType.STORE_TYPE_PACK)
                        .setWeightLimit(GAME_OPTIONS.inventoryLimits.all);

        for (GameItem item : items) {
            Item itemProto = item.toProto();
            p.addItemList(itemProto);
        }

        this.setData(p.build());
    }

    /** Initialize the pack once; append the remaining saved items before AvatarDataNotify. */
    public static List<BasePacket> inventoryPackets(Iterable<GameItem> inventory) {
        // Changes to these materials also set separate chest, furniture or widget
        // indicators that removing the generic new-item mark cannot clear.
        var ordered = new ArrayList<GameItem>();
        var remaining = new ArrayList<GameItem>();
        for (var item : inventory) {
            if (hasMaterialIndicator(item)) ordered.add(item);
            else remaining.add(item);
        }
        ordered.addAll(remaining);

        var packets = new ArrayList<BasePacket>();
        var batch = new ArrayList<GameItem>();
        int bytes = 64;
        for (var item : ordered) {
            int size = item.toProto().getSerializedSize();
            int entryBytes = 2 + CodedOutputStream.computeUInt32SizeNoTag(size) + size;
            if (!batch.isEmpty() && bytes + entryBytes > BATCH_BYTES) {
                appendBatch(packets, batch);
                batch.clear();
                bytes = 64;
            }
            batch.add(item);
            bytes += entryBytes;
        }
        if (!batch.isEmpty() || packets.isEmpty()) appendBatch(packets, batch);
        return packets;
    }

    private static boolean hasMaterialIndicator(GameItem item) {
        if (item.getItemType() != ItemType.ITEM_MATERIAL) return false;
        var data = item.getItemData();
        return switch (data.getMaterialType()) {
            case MATERIAL_CHEST, MATERIAL_SELECTABLE_CHEST, MATERIAL_CHEST_BATCH_USE,
                    MATERIAL_FURNITURE_FORMULA, MATERIAL_FURNITURE_SUITE_FORMULA, MATERIAL_WIDGET,
                    MATERIAL_ARANARA, MATERIAL_RENAME_ITEM, MATERIAL_GCG_EXCHANGE_ITEM,
                    MATERIAL_QUEST_EVENT_BOOK, MATERIAL_PHOTO_DISPLAY_BOOK, MATERIAL_REMUS_MUSIC_BOX -> true;
            default -> data.getItemUse() != null && data.getItemUse().stream()
                    .anyMatch(use -> use.getUseOp() == ItemUseOp.ITEM_USE_COMBINE_ITEM);
        };
    }

    private static void appendBatch(List<BasePacket> packets, List<GameItem> items) {
        if (packets.isEmpty()) {
            packets.add(new PacketPlayerStoreNotify(items));
            return;
        }

        // Another PlayerStoreNotify would clear all previous batches. The incremental
        // packet instead flags additions, so undo those marks for restored items only.
        packets.add(new PacketStoreItemChangeNotify(items));
        int[] restored = items.stream()
                .mapToLong(GameItem::getGuid)
                .filter(guid -> guid > 0 && guid <= 0xffff_ffffL)
                .mapToInt(guid -> (int) guid)
                .toArray();
        if (restored.length > 0) packets.add(RedPointMessages48.removeBagNew(restored));
    }
}
