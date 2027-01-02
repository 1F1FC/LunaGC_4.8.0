package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.quest.Aranyaka48;
import emu.grasscutter.game.quest.FairyTalesQuest48;
import emu.grasscutter.game.quest.enums.QuestState;
import emu.grasscutter.game.quest.StatueInteraction48;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.QuestListNotifyOuterClass.QuestListNotify;
import emu.grasscutter.net.proto.QuestOuterClass.Quest;
import java.util.List;

public class PacketQuestListNotify extends BasePacket {

    public PacketQuestListNotify(Player player) {
        this(snapshot(player));
    }

    private PacketQuestListNotify(List<Quest> quests) {
        super(PacketOpcodes.QuestListNotify, true);
        setData(QuestListNotify.newBuilder().addAllQuestList(quests));
    }

    public static void send(Player player) {
        QuestProgressPackets.snapshot(player, snapshot(player), PacketQuestListNotify::new, PacketQuestListUpdateNotify::new);
    }

    private static List<Quest> snapshot(Player player) {
        QuestListNotify.Builder proto = QuestListNotify.newBuilder();
        var statueStates = StatueInteraction48.unlockedQuestStates(player);
        boolean compact = QuestProgressPackets.compactHistory(player);

        player
                .getQuestManager()
                .forEachQuest(
                        quest -> {
                            if (quest.getState() != QuestState.QUEST_STATE_UNSTARTED) {
                                // Active/replayed chapters retain all started steps. Keep explicit
                                // states for client scene conditions even on a fully finished save.
                                var main = quest.getMainQuest();
                                int id = quest.getSubQuestId();
                                if (compact && main.isFinished() && !main.isReplaying()
                                        && !FairyTalesQuest48.supports(quest.getMainQuestId())
                                        && !statueStates.containsKey(id) && !Aranyaka48.isStoryStep(id)
                                        && id != 7067602 && id != 7067803) return;
                                var actual = quest.toProto();
                                var statue = statueStates.remove(quest.getSubQuestId());
                                proto.addQuestList(statue == null ? actual
                                        : actual.toBuilder().setState(statue.getState()).build());
                            }
                        });

        proto.addAllQuestList(statueStates.values());
        proto.addAllQuestList(Aranyaka48.missingStory(player));
        return proto.getQuestListList();
    }
}
