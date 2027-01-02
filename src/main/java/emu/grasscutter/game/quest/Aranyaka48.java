package emu.grasscutter.game.quest;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;
import static emu.grasscutter.game.quest.enums.QuestExec.QUEST_EXEC_MODIFY_ARANARA_COLLECTION_STATE;
import static emu.grasscutter.game.quest.enums.QuestState.*;
import static emu.grasscutter.net.proto.AranaraCollectionStateOuterClass.AranaraCollectionState.*;

import emu.grasscutter.data.excels.quest.QuestData.QuestExecParam;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto.AranaraCollectionStateOuterClass.AranaraCollectionState;
import emu.grasscutter.net.proto.PushTipsDataOuterClass.PushTipsData;
import emu.grasscutter.net.proto.QuestOuterClass.Quest;
import emu.grasscutter.server.packet.send.*;
import java.util.*;

/** Client-side Aranyaka catalog. Never creates, finishes or saves a GameQuest. */
public final class Aranyaka48 {
    public static final int ITEM_ID = 220055;

    // SubQuestCatalog show/hide conditions for the six Aranyaka chapters (105–110).
    private static final int[] STORY = {
        7300001, 7300005, 7300009, 7300010, 7300020, 7301301, 7301303, 7301415, 7301417,
        7301503, 7301517, 7301601, 7301617, 7301714, 7301802, 7301822, 7302103, 7302515,
        7302613, 7302705, 7302714, 7303201, 7303208, 7303210, 7303301, 7303511, 7303610,
        7303620, 7303633, 7303634, 7303635, 7303637, 7303803, 7304301, 7305001, 7305604,
        7305706, 7305804, 7306106, 7306126, 7306205, 7306208, 7306212, 7306214, 7306223,
        7306229, 7306307, 7306334, 7306601, 7306603, 7306617, 7306631, 7306640, 7306806,
        7307105, 7307301, 7307305, 7307307, 7307308, 7307309, 7307310, 7307312, 7307313,
        7308005, 7308006, 7308103, 7309905, 7321308, 7322701, 7326301
    };

    // GlobalWatcher finish conditions -> TutorialCatalog push tips, in book order.
    private record Song(int quest, int tip) {}

    private static final List<Song> SONGS =
            List.of(
                    new Song(7300309, 12001),
                    new Song(7307301, 12004),
                    new Song(7306905, 12005),
                    new Song(7307407, 12006),
                    new Song(7307011, 12007),
                    new Song(7301822, 12008),
                    new Song(7306126, 12012));

    private Aranyaka48() {}

    private static boolean canSync(Player player) {
        // Inventory-only grants can run before quests are attached. Login will retry the snapshot.
        return player != null
                && player.getQuestManager() != null
                && player.getInventory() != null
                && player.getInventory().getItemCountById(ITEM_ID) > 0;
    }

    private static GameQuest saved(Player player, int id) {
        var parent = player.getQuestManager().getMainQuestById(id / 100);
        return parent == null ? null : parent.getChildQuestById(id);
    }

    public static boolean isStoryStep(int id) {
        return Arrays.binarySearch(STORY, id) >= 0;
    }

    public static List<Quest> missingStory(Player player) {
        if (GAME_OPTIONS.questing.enabled || !canSync(player)) return List.of();
        var result = new ArrayList<Quest>();
        for (int id : STORY) {
            var actual = saved(player, id);
            // PacketQuestListNotify includes these story steps even with compact history.
            if (actual != null && actual.getState() != QUEST_STATE_UNSTARTED) continue;
            result.add(
                    Quest.newBuilder()
                            .setQuestId(id)
                            .setParentQuestId(id / 100)
                            .setState(QUEST_STATE_FINISHED.getValue())
                            .build());
        }
        return result;
    }

    private static PushTipsData tutorial(Song song) {
        // 4.8 keeps state 3 in the read list, without asking the player to dismiss a tutorial.
        return PushTipsData.newBuilder().setPushTipsId(song.tip()).setState(3).build();
    }

    public static void onLogin(Player player) {
        if (canSync(player)) sendPages(player, true);
    }

    public static void onObtained(Player player) {
        if (!canSync(player)) return;
        var story = missingStory(player);
        if (!story.isEmpty()) player.sendPacket(new PacketQuestListUpdateNotify(story));
        sendPages(player, false);
    }

    private static void sendPages(Player player, boolean login) {
        var tips = new ArrayList<PushTipsData>();
        for (Song song : SONGS) {
            var quest = saved(player, song.quest());
            if (!GAME_OPTIONS.questing.enabled
                    || (quest != null && quest.getState() == QUEST_STATE_FINISHED)) {
                tips.add(tutorial(song));
            }
        }
        if (!tips.isEmpty()) {
            player.sendPacket(
                    login ? new PacketPushTipsAllDataNotify(tips) : new PacketPushTipsChangeNotify(tips));
        }
        sendAlbum(player);
    }

    public static void onQuestFinished(GameQuest quest) {
        if (!GAME_OPTIONS.questing.enabled) return;
        for (Song song : SONGS) {
            if (song.quest() == quest.getSubQuestId() && canSync(quest.getOwner())) {
                quest.getOwner().sendPacket(new PacketPushTipsChangeNotify(List.of(tutorial(song))));
                return;
            }
        }
    }

    // Rebuild from persisted quest progress so reconnects and pre-v105 saves agree.
    public static void sendAlbum(Player player) {
        if (!canSync(player)) return;
        var photos = new TreeMap<Integer, AranaraCollectionState>();
        if (!GAME_OPTIONS.questing.enabled) {
            // Collected exposes the picture. Finished is reserved for an actual solved location.
            for (int id = 1; id <= 15; id++) photos.put(id, ARANARA_COLLECTION_STATE_COLLECTED);
        }
        player
                .getQuestManager()
                .forEachQuest(
                        quest -> {
                            var data = quest.getQuestData();
                            if (data == null
                                    || (quest.getState() != QUEST_STATE_UNFINISHED
                                            && quest.getState() != QUEST_STATE_FINISHED)) return;
                            apply(photos, data.getBeginExec());
                            if (quest.getState() == QUEST_STATE_FINISHED) apply(photos, data.getFinishExec());
                        });
        if (!photos.isEmpty()) player.sendPacket(new PacketAranaraCollectionDataNotify(photos));
    }

    private static void apply(
            Map<Integer, AranaraCollectionState> photos, List<QuestExecParam> actions) {
        if (actions == null) return;
        for (var action : actions) {
            if (action.getType() != QUEST_EXEC_MODIFY_ARANARA_COLLECTION_STATE) continue;
            var args = action.getParam();
            if (args == null || args.length < 3 || !"1".equals(args[0])) continue;
            try {
                int id = Integer.parseInt(args[1]);
                var state = AranaraCollectionState.forNumber(Integer.parseInt(args[2]));
                if (id < 1 || id > 15 || state == null || state == ARANARA_COLLECTION_STATE_NONE) continue;
                photos.merge(id, state, (a, b) -> a.getNumber() >= b.getNumber() ? a : b);
            } catch (NumberFormatException ignored) {
                // Ignore malformed optional resource rows without interrupting login.
            }
        }
    }
}
