package emu.grasscutter.game.quest;

import static emu.grasscutter.game.quest.enums.QuestState.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.MainQuestData;
import emu.grasscutter.data.excels.quest.QuestData;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.packet.PacketOpcodes;
import emu.grasscutter.net.proto.QuestListUpdateNotifyOuterClass.QuestListUpdateNotify;
import emu.grasscutter.net.proto.QuestListNotifyOuterClass.QuestListNotify;
import emu.grasscutter.net.proto.FinishedParentQuestNotifyOuterClass.FinishedParentQuestNotify;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.*;
import java.util.*;
import org.junit.jupiter.api.*;

class QuestBatchTest {
    private final Gson json = new Gson();
    private final Deque<Runnable> restore = new ArrayDeque<>();
    private final List<BasePacket> sent = new ArrayList<>();
    private QuestManager manager;

    private <T> void put(Map<Integer,T> map, int id, T value) {
        var old = map.put(id, value);
        restore.push(() -> { if (old == null) map.remove(id); else map.put(id, old); });
    }

    private void install(int id, int count) {
        // The last step is present only in Excel, like 143 rows in the local 4.8 pack.
        var steps = new StringJoiner(",");
        for (int i = 1; i <= count; i++) {
            int subId = 100 * id + i;
            if (i < count) steps.add("{\"subId\":" + subId + "}");
            put(GameData.getQuestDataMap(), subId, json.fromJson(
                    "{\"mainId\":" + id + ",\"subId\":" + subId
                    + ",\"order\":" + i + ",\"finishCond\":[{}],\"failCond\":[],\"acceptCond\":[]}", QuestData.class));
        }
        put(GameData.getMainQuestDataMap(), id, json.fromJson(
                "{\"id\":" + id + ",\"rewardIdList\":[123],\"subQuests\":[" + steps + "]}", MainQuestData.class));
    }

    @BeforeEach void setup() {
        assertNotNull(Grasscutter.getConfig());
        var player = new Player() {
            @Override public void sendPacket(BasePacket packet) { sent.add(packet); }
            @Override public void save() { fail("unexpected player save"); }
        };
        manager = player.getQuestManager();
        for (int id : List.of(98001, 98002, 98003)) install(id, 3);
    }

    @AfterEach void cleanup() { restore.forEach(Runnable::run); }

    private GameMainQuest accept(int id) {
        var main = manager.addMainQuest(GameData.getQuestDataMap().get(id * 100 + 1));
        main.getChildQuestById(id * 100 + 1).setState(QUEST_STATE_UNFINISHED);
        return main;
    }

    @Test void currentFinishesOnlyChainsWithActiveStepsAndIncludesExcelOnlyRows() throws Exception {
        var main = accept(98001);
        main.getChildQuestById(9800101).setStartTime(12);
        main.getChildQuestById(9800102).setState(QUEST_STATE_FAILED);
        var inactive = manager.addMainQuest(GameData.getQuestDataMap().get(9800201));
        manager.getAcceptProgressLists().put(9800101, new int[]{1});
        manager.getPlayer().getActiveQuestTimers().add(98001);
        var targets = QuestBatch.CURRENT.targets(manager);
        assertEquals(Set.of(98001), targets);
        var later = accept(98003);
        var result = QuestBatch.finish(manager, targets, rows -> assertEquals(1, rows.size()));
        assertEquals(new QuestBatch.Result(1, 3), result);
        assertEquals(12, manager.getQuestById(9800101).getStartTime());
        assertSame(later, manager.getMainQuestById(98003));
        assertSame(inactive, manager.getMainQuestById(98002));
        assertTrue(manager.getMainQuestById(98001).isFinished());
        assertFalse(manager.getAcceptProgressLists().containsKey(9800101));
        assertFalse(manager.getPlayer().getActiveQuestTimers().contains(98001));
        assertEquals(2, sent.size());
        assertEquals(PacketOpcodes.FinishedParentQuestUpdateNotify, sent.get(0).getOpcode());
        assertEquals(PacketOpcodes.QuestListUpdateNotify, sent.get(1).getOpcode());
        var update = QuestListUpdateNotify.parseFrom(sent.get(1).getData());
        assertEquals(3, update.getQuestListCount());
        for (var step : update.getQuestListList()) {
            assertEquals(3, step.getState());
            assertEquals(List.of(1), step.getFinishProgressListList());
        }
        assertEquals(new QuestBatch.Result(0, 0), QuestBatch.finish(manager, targets, rows -> fail()));
        assertEquals(2, sent.size());
    }

    @Test void summerExcludesWorldQuestsAndUnrelatedParents() {
        assertEquals(Set.of(40162, 40163, 40164, 40165), QuestBatch.SUMMER.targets(manager));
        assertTrue(QuestBatch.ALL.targets(manager).containsAll(Set.of(98001,98002,98003)));
        assertEquals(new QuestBatch.Result(0, 0),
                QuestBatch.finish(manager, QuestBatch.CURRENT.targets(manager), rows -> fail()));
        assertTrue(sent.isEmpty());
    }

    @Test void failedSaveDoesNotPublishPartialStateOrPackets() {
        var active = accept(98001);
        assertThrows(IllegalStateException.class, () -> QuestBatch.finish(manager, Set.of(98001, 98002),
                rows -> { throw new IllegalStateException("fixture"); }));
        assertSame(active, manager.getMainQuestById(98001));
        assertEquals(QUEST_STATE_UNFINISHED, manager.getQuestById(9800101).getState());
        assertNull(manager.getMainQuestById(98002));
        assertTrue(sent.isEmpty());
    }

    @Test void replayRetainsSavedTalkAndOriginalCompletionTime() {
        var ids = Set.of(98001);
        QuestBatch.finish(manager, ids, rows -> {});
        var main = manager.getMainQuestById(98001);
        main.getTalks().put(12, new MainQuestData.TalkData(12, ""));
        main.getChildQuestById(9800102).setFinishTime(123);
        main.beginReplay(main.getChildQuestById(9800101));
        main.getChildQuestById(9800101).setState(QUEST_STATE_UNFINISHED);
        QuestBatch.finish(manager, ids, rows -> {});
        var completed = manager.getMainQuestById(98001);
        assertFalse(completed.isReplaying());
        assertFalse(completed.isActive());
        assertTrue(completed.getTalks().containsKey(12));
        assertEquals(123, manager.getQuestById(9800102).getFinishTime());
    }

    private Set<Integer> largeHistory() {
        Set<Integer> ids = new HashSet<>();
        for (int id = 98100; id < 98160; id++) {
            install(id, 80);
            ids.add(id);
        }
        QuestBatch.finish(manager, ids, rows -> {});
        return ids;
    }

    @Test void largeLoginNeverReplaysClosedActorsThroughLiveUpdates() throws Exception {
        var ids = largeHistory();
        assertEquals(2, sent.size());
        for (int pass = 0; pass < 2; pass++) {
            if (pass == 1) {
                sent.clear();
                PacketFinishedParentQuestNotify.send(manager.getPlayer());
                PacketQuestListNotify.send(manager.getPlayer());
            }
            assertEquals(List.of(PacketOpcodes.FinishedParentQuestNotify, PacketOpcodes.QuestListNotify),
                    sent.stream().map(BasePacket::getOpcode).toList());
            var parents = FinishedParentQuestNotify.parseFrom(sent.get(0).getData()).getParentQuestListList();
            assertEquals(ids.size(), parents.size());
            for (var row : parents) {
                assertTrue(ids.contains(row.getParentQuestId()));
                assertTrue(row.getIsFinished());
                assertEquals(0, row.getChildQuestListCount());
                assertEquals(5, row.getQuestVarCount());
                var saved = manager.getMainQuestById(row.getParentQuestId());
                assertEquals(80, saved.getChildQuests().size());
                assertTrue(saved.getChildQuests().values().stream().allMatch(q -> q.getState() == QUEST_STATE_FINISHED));
            }
            assertEquals(0, QuestListNotify.parseFrom(sent.get(1).getData()).getQuestListCount());
            for (var p : sent) assertTrue(Protocol48.outbound(p).getData().length <= 32768);
        }
    }

    @Test void compactHistoryRetainsActiveAndReplayedStepsIncludingTheirParents() throws Exception {
        largeHistory();
        var parent = manager.getMainQuestById(98100);
        parent.beginReplay(parent.getChildQuestById(9810004));
        parent.getChildQuestById(9810004).setState(QUEST_STATE_UNFINISHED);
        accept(98001);
        sent.clear();
        PacketFinishedParentQuestNotify.send(manager.getPlayer());
        PacketQuestListNotify.send(manager.getPlayer());
        assertEquals(2, sent.size());
        var parents = FinishedParentQuestNotify.parseFrom(sent.get(0).getData()).getParentQuestListList();
        var replay = parents.stream().filter(row -> row.getParentQuestId() == 98100).findFirst().orElseThrow();
        assertFalse(replay.getIsFinished());
        assertEquals(4, replay.getChildQuestListCount());
        var entries = QuestListNotify.parseFrom(sent.get(1).getData()).getQuestListList();
        assertEquals(5, entries.size());
        assertEquals(Set.of(9810004, 9800101), entries.stream().filter(q -> q.getState() == 2)
                .map(q -> q.getQuestId()).collect(java.util.stream.Collectors.toSet()));
        assertTrue(parent.isReplaying());
        assertEquals(QUEST_STATE_UNSTARTED, manager.getQuestById(9810005).getState());
    }
}
