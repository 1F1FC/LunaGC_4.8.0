package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.quest.GameMainQuest;
import emu.grasscutter.game.quest.enums.ParentQuestState;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.FinishedParentQuestNotifyOuterClass.FinishedParentQuestNotify;
import emu.grasscutter.net.proto.ParentQuestOuterClass.ParentQuest;
import java.util.List;

public class PacketFinishedParentQuestNotify extends BasePacket {

    public PacketFinishedParentQuestNotify(Player player) {
        this(snapshot(player));
    }

    private PacketFinishedParentQuestNotify(List<ParentQuest> parents) {
        super(PacketOpcodes.FinishedParentQuestNotify, true);
        setData(FinishedParentQuestNotify.newBuilder().addAllParentQuestList(parents));
    }

    public static void send(Player player) {
        QuestProgressPackets.snapshot(player, snapshot(player),
                PacketFinishedParentQuestNotify::new, PacketFinishedParentQuestUpdateNotify::new);
    }

    private static List<ParentQuest> snapshot(Player player) {
        FinishedParentQuestNotify.Builder proto = FinishedParentQuestNotify.newBuilder();

        boolean compact = QuestProgressPackets.compactHistory(player);
        for (GameMainQuest mainQuest : player.getQuestManager().getMainQuests().values()) {
            // Canceled Quests do not appear in this packet
            if (mainQuest.getState() != ParentQuestState.PARENT_QUEST_STATE_CANCELED) {
                if (compact && mainQuest.isFinished() && !mainQuest.isReplaying()) {
                    // Closed history has no live child actors. Keep its completion and
                    // variables, including nonzero values used by scene conditions.
                    var history = ParentQuest.newBuilder().setParentQuestId(mainQuest.getParentQuestId())
                            .setParentQuestState(mainQuest.getState().getValue()).setIsFinished(true);
                    for (int value : mainQuest.getQuestVars()) history.addQuestVar(value);
                    proto.addParentQuestList(history);
                } else {
                    proto.addParentQuestList(mainQuest.toProto(true));
                }
            }
        }

        return proto.getParentQuestListList();
    }
}
