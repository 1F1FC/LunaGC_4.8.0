package emu.grasscutter.server.packet.send;

import com.google.protobuf.MessageLite;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.quest.GameMainQuest;
import emu.grasscutter.net.packet.BasePacket;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;

/** Initialize the client list once. Additional chunks must append, never reset it. */
public final class QuestProgressPackets {
    private QuestProgressPackets() {}

    // As with the inventory snapshot, stay well below the KCP fragment limit.
    private static final int BATCH_BYTES = 32 * 1024;

    // A full quest history must not be replayed as thousands of live changes. 4.8
    // queues 8625 during PostInitLuaGlobal, before all quest actor configs exist.
    // A compact 4.8 history fits in one snapshot below the 128-fragment window.
    private static final int SNAPSHOT_BYTES = 112 * 1024;

    public static boolean compactHistory(Player player) {
        return largeHistory(player.getQuestManager().getMainQuests().values());
    }

    private static boolean largeHistory(Collection<GameMainQuest> parents) {
        int archived = 0;
        for (var parent : parents) {
            if (!parent.isFinished() || parent.isReplaying()) continue;
            archived += parent.getChildQuests().size();
            if (archived >= 1024) return true;
        }
        return false;
    }

    static <T extends MessageLite> void snapshot(Player player, List<T> rows,
            Function<List<T>, BasePacket> first, Function<List<T>, BasePacket> update) {
        var packet = first.apply(rows);
        if (packet.getData().length <= SNAPSHOT_BYTES) {
            player.sendPacket(packet);
            if (compactHistory(player))
                Grasscutter.getLogger().info("[QuestSync] {} rows={} bytes={} compact=true",
                        packet.getClass().getSimpleName(), rows.size(), packet.getData().length);
            return;
        }
        // Exceptional saves with many simultaneously active quests still need chunking.
        send(player, rows, first, update);
    }

    static <T extends MessageLite> void send(Player player, List<T> rows,
            Function<List<T>, BasePacket> first, Function<List<T>, BasePacket> update) {
        int start = 0, bytes = 0;
        for (int i = 0; i < rows.size(); i++) {
            int size = rows.get(i).getSerializedSize() + 8; // field tag and length
            if (i > start && bytes + size > BATCH_BYTES) {
                player.sendPacket((start == 0 ? first : update).apply(rows.subList(start, i)));
                start = i;
                bytes = 0;
            }
            bytes += size;
        }
        // An empty initial snapshot is also meaningful to the client.
        player.sendPacket((start == 0 ? first : update).apply(rows.subList(start, rows.size())));
    }

    public static void finished(Player player, List<GameMainQuest> changed) {
        if (changed.isEmpty()) return;
        if (largeHistory(changed)) {
            // The manager already contains the committed result. Replace both lists
            // together so the old live objectives disappear without running their scripts.
            PacketFinishedParentQuestNotify.send(player);
            PacketQuestListNotify.send(player);
            return;
        }
        var parents = changed.stream().map(main -> main.toProto(true)).toList();
        send(player, parents, PacketFinishedParentQuestUpdateNotify::new, PacketFinishedParentQuestUpdateNotify::new);
        var children = changed.stream().flatMap(main -> main.getChildQuests().values().stream())
                .map(quest -> quest.toProto()).toList();
        if (!children.isEmpty())
            send(player, children, PacketQuestListUpdateNotify::new, PacketQuestListUpdateNotify::new);
    }
}
