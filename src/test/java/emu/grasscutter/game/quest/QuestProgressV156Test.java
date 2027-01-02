package emu.grasscutter.game.quest;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;
import static emu.grasscutter.game.quest.enums.QuestState.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.MainQuestData;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.data.excels.quest.QuestData;
import emu.grasscutter.game.entity.GameEntity;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.quest.enums.*;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.AddQuestContentProgressReqOuterClass.AddQuestContentProgressReq;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import sun.misc.Unsafe;

class QuestProgressV156Test {
    // Selected 4.8 Excel/BinOutput rows. No group scripts or resource pack are needed.
    private static class Fixture {
        MainQuestData parent;
        List<QuestData> steps;
    }
    private static final Gson JSON = new Gson();
    private static final int MAIN = 40163;
    private static final int TALK = 4016304;
    private static final int PLOT = 4016329;
    private static final int NEXT = 4016305;
    private static final int END = 4016319;
    private final Deque<Runnable> cleanup = new ArrayDeque<>();
    private final List<BasePacket> sent = new CopyOnWriteArrayList<>();
    private Player player;
    private QuestManager manager;
    private GameMainQuest main;
    private GameServerPacketHandler handler;
    private boolean story;

    private static class TestScene extends Scene {
        TestScene() { super(null, null); }
        @Override public GameEntity getEntityById(int id) { return null; }
    }

    private static <T> T empty(Class<T> type) throws Exception {
        var f = Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        return type.cast(((Unsafe) f.get(null)).allocateInstance(type));
    }

    private static void set(Object target, Class<?> type, String name, Object value) throws Exception {
        var field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private <K,V> void install(Map<K,V> map, K key, V value) {
        var old = map.put(key, value);
        cleanup.push(() -> {
            if (old == null) map.remove(key);
            else map.put(key, old);
        });
    }

    @BeforeEach void prepare() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        story = GAME_OPTIONS.questing.enabled;
        GAME_OPTIONS.questing.enabled = false;
        Fixture data;
        try (var in = new InputStreamReader(getClass().getResourceAsStream(
                "/protocol48/quest-40163.json"), StandardCharsets.UTF_8)) {
            data = JSON.fromJson(in, Fixture.class);
        }
        install(GameData.getMainQuestDataMap(), MAIN, data.parent);
        for (var step : data.steps) {
            install(GameData.getQuestDataMap(), step.getId(), step);
            for (var cond : step.getAcceptCond()) {
                install(GameData.getBeginCondQuestMap(), cond.asKey(), new ArrayList<>());
            }
        }
        data.steps.forEach(QuestData::onLoad);
        data.parent.onLoad();
        var chapter = JSON.fromJson(
                "{\"id\":10193,\"beginQuestId\":4016302,\"endQuestId\":4016319}", ChapterData.class);
        install(GameData.getChapterDataMap(), 10193, chapter);
        install(ChapterData.getBeginQuestChapterMap(), 4016302, chapter);
        install(ChapterData.getEndQuestChapterMap(), END, chapter);
        for (int id : List.of(TALK, NEXT)) {
            var talk = new TalkConfigData();
            talk.setId(id);
            talk.setQuestId(MAIN);
            talk.onLoad();
            install(GameData.getTalkConfigDataMap(), id, talk);
            install(GameData.getQuestTalkMap(), id, MAIN);
        }

        var server = empty(GameServer.class);
        set(server, GameServer.class, "questSystem", new QuestSystem(server));
        player = new Player() {
            @Override public void sendPacket(BasePacket packet) { sent.add(packet); }
            @Override public void save() {}
        };
        var session = new GameSession(server) {
            @Override public SessionState getState() { return SessionState.ACTIVE; }
            @Override public void send(BasePacket packet) { sent.add(packet); }
        };
        session.setPlayer(player);
        player.setWorld(empty(World.class));
        player.setScene(empty(TestScene.class));
        manager = player.getQuestManager();
        main = new GameMainQuest(player, MAIN) {
            @Override public void save() {}
        };
        manager.getMainQuests().put(MAIN, main);
        handler = empty(GameServerPacketHandler.class);
        set(handler, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<>());
        handler.registerPacketHandler(HandlerAddQuestContentProgressReq.class);
        handler.registerPacketHandler(HandlerNpcTalkReq.class);
    }

    // An action may enqueue further actions. Wait for a stable tail without sleeping.
    private void drain() throws Exception {
        var field = QuestManager.class.getDeclaredField("pendingEvents");
        field.setAccessible(true);
        for (int i = 0; i < 100; i++) {
            var tail = (CompletableFuture<?>) field.get(manager);
            tail.get(5, TimeUnit.SECONDS);
            if (tail == field.get(manager)) return;
        }
        fail("Quest queue did not settle");
    }

    @AfterEach void restore() throws Exception {
        try {
            if (manager != null) drain();
        } finally {
            cleanup.forEach(Runnable::run);
            GAME_OPTIONS.questing.enabled = story;
        }
    }

    private GameQuest step(int id) { return main.getChildQuestById(id); }

    private void receive(int opcode, String hex) throws Exception {
        handler.handle(player.getSession(), opcode, new byte[0], HexFormat.of().parseHex(hex));
        drain();
    }

    private UnknownFieldSet last(int opcode) throws Exception {
        for (int i = sent.size() - 1; i >= 0; --i) {
            var wire = Protocol48.outbound(sent.get(i));
            if (wire != null && wire.getOpcode() == opcode)
                return UnknownFieldSet.parseFrom(wire.getData());
        }
        throw new AssertionError("Missing packet " + opcode + " in " + sent);
    }

    private static long number(UnknownFieldSet msg, int tag) {
        var values = msg.getField(tag).getVarintList();
        return values.isEmpty() ? 0 : values.get(0);
    }

    private static UnknownFieldSet first(UnknownFieldSet msg, int tag) throws Exception {
        return UnknownFieldSet.parseFrom(msg.getField(tag).getLengthDelimitedList().get(0));
    }

    private void oldCompletion() throws Exception {
        set(main, GameMainQuest.class, "state", ParentQuestState.PARENT_QUEST_STATE_FINISHED);
        set(main, GameMainQuest.class, "isFinished", true);
        for (int id : List.of(TALK, PLOT, NEXT, END)) {
            step(id).setState(QUEST_STATE_FINISHED);
            step(id).setFinishTime(110);
        }
        player.getTalkManager().saveTalkToQuest(NEXT, MAIN);
    }

    @Test void parentAndChapterReflectTheNewChildOnAddAndLogin() throws Exception {
        manager.addQuest(TALK);
        drain();
        var parent = first(last(8625), 13);
        assertEquals(MAIN, number(parent, 2));
        assertTrue(number(parent, 1) > 0);
        assertEquals(TALK, number(first(parent, 3), 5));
        assertEquals(2, number(first(parent, 3), 12));
        assertEquals(TALK, number(first(last(22545), 4), 1));
        assertEquals(10193, number(last(8639), 3));
        assertEquals(2, number(last(8639), 7));
        sent.clear();
        player.sendPacket(new PacketFinishedParentQuestNotify(player));
        player.sendPacket(new PacketQuestListNotify(player));
        manager.sendSkippedChapterStarts();
        assertEquals(TALK, number(first(first(last(2779), 7), 3), 5));
        assertEquals(TALK, number(first(last(9266), 11), 1));
        assertEquals(10193, number(last(8639), 3));
    }

    @Test void replayKeepsHistoryAndAdvancesThroughRealTalkAndPlotRequests() throws Exception {
        oldCompletion();
        var previous = step(TALK);
        var active = manager.addQuest(TALK);
        drain();
        assertTrue(main.isFinished());
        assertTrue(main.isReplaying());
        assertEquals(QUEST_STATE_FINISHED, previous.getState());
        assertEquals(0, active.getFinishTime());
        assertEquals(QUEST_STATE_UNSTARTED, step(END).getState());
        assertEquals(0, number(first(last(8625), 13), 14));
        assertEquals(0, number(first(last(8625), 13), 4));
        assertEquals(1, last(9266).getField(11).getLengthDelimitedList().size());
        assertTrue(manager.getActiveMainQuests().contains(main));
        assertSame(active, manager.addQuest(TALK));
        receive(4726, "40b091f501");
        assertEquals(QUEST_STATE_FINISHED, active.getState());
        assertEquals(QUEST_STATE_UNFINISHED, step(PLOT).getState());
        var next = step(NEXT);
        assertEquals(QUEST_STATE_UNFINISHED, next.getState());
        receive(555, "4001580460c991f501");
        assertEquals(QUEST_STATE_FINISHED, step(PLOT).getState());
        assertSame(next, step(NEXT));
        assertEquals(QUEST_STATE_UNFINISHED, next.getState());
        receive(4726, "40b191f501");
        assertEquals(QUEST_STATE_FINISHED, next.getState());
        assertEquals(QUEST_STATE_UNFINISHED, step(4016306).getState());
        step(END).finish();
        drain();
        assertFalse(main.isReplaying());
        assertFalse(main.isActive());
        assertTrue(main.toProto(true).getIsFinished());
        assertEquals(0, sent.stream().filter(PacketCodexDataUpdateNotify.class::isInstance).count());
    }

    @Test void capturedPlotCompletesOnlyMatchingActiveStepOnce() throws Exception {
        var raw = HexFormat.of().parseHex("4001580460c291f501");
        var req = AddQuestContentProgressReq.parseFrom(Protocol48.inbound("AddQuestContentProgressReq", raw));
        assertEquals(1, req.getAddProgress());
        assertEquals(4, req.getContentType());
        assertEquals(4016322, req.getParam());
        manager.addQuest(4016322);
        drain();
        receive(555, "4001580460c991f501");
        assertEquals(QUEST_STATE_UNFINISHED, step(4016322).getState());
        receive(555, "4001580460c291f501");
        assertEquals(4, number(last(4418), 5));
        assertEquals(0, number(last(4418), 1));
        assertEquals(QUEST_STATE_FINISHED, step(4016322).getState());
        var next = step(4016321);
        assertEquals(QUEST_STATE_UNFINISHED, next.getState());
        sent.clear();
        receive(555, "4001580460c291f501");
        assertEquals(0, sent.stream().filter(PacketQuestListUpdateNotify.class::isInstance).count());
    }

    @Test void unsupportedProgressCannotForgeTalkOrCompleteAPlot() throws Exception {
        manager.addQuest(TALK);
        drain();
        receive(555, "4001580260b091f501");
        assertEquals(403, number(last(4418), 1));
        assertEquals(QUEST_STATE_UNFINISHED, step(TALK).getState());
        receive(555, "4002580460c991f501");
        assertEquals(403, number(last(4418), 1));
        assertEquals(QUEST_STATE_UNSTARTED, step(PLOT).getState());
    }

    @Test void storyModeStillWaitsForTheConfiguredPlot() throws Exception {
        GAME_OPTIONS.questing.enabled = true;
        manager.addQuest(TALK);
        drain();
        receive(4726, "40b091f501");
        assertEquals(QUEST_STATE_UNFINISHED, step(PLOT).getState());
        assertEquals(QUEST_STATE_UNSTARTED, step(NEXT).getState());
        receive(555, "4001580460c991f501");
        assertEquals(QUEST_STATE_UNFINISHED, step(NEXT).getState());
    }

    @Test void oldSaveResumesOnlyAnObjectiveStartedAfterParentCompletion() throws Exception {
        oldCompletion();
        var old = step(4016302);
        old.setState(QUEST_STATE_UNFINISHED);
        old.setStartTime(90);
        main.resumeLegacyReplay();
        assertFalse(main.isActive());
        var live = step(4016330);
        live.setState(QUEST_STATE_UNFINISHED);
        live.setStartTime(120);
        main.resumeLegacyReplay();
        manager.onLogin();
        drain();
        assertSame(live, step(4016330));
        assertEquals(QUEST_STATE_UNSTARTED, step(END).getState());
        receive(555, "4001580460ca91f501");
        assertEquals(QUEST_STATE_FINISHED, live.getState());
        assertEquals(QUEST_STATE_UNFINISHED, step(4016307).getState());
    }

    @Test void multipleNewerObjectivesSurviveLegacyReplayRecovery() throws Exception {
        oldCompletion();
        var a = step(4016312);
        var b = step(4016313);
        for (var objective : List.of(a, b)) {
            objective.setStartTime(130);
            objective.setState(QUEST_STATE_UNFINISHED);
        }
        main.resumeLegacyReplay();
        assertEquals(Set.of(a, b), new HashSet<>(main.getActiveQuests()));
        assertEquals(QUEST_STATE_UNSTARTED, step(END).getState());
    }

    @Test void optionalPlotExpiresWhenTheParallelDialogueFinishesFirst() throws Exception {
        manager.addQuest(TALK);
        drain();
        receive(4726, "40b091f501");
        assertEquals(QUEST_STATE_UNFINISHED, step(NEXT).getState());
        receive(4726, "40b191f501");
        assertEquals(QUEST_STATE_FAILED, step(PLOT).getState());
        assertEquals(QUEST_STATE_UNFINISHED, step(4016306).getState());
        receive(555, "4001580460c991f501");
        assertEquals(QUEST_STATE_FAILED, step(PLOT).getState());
    }

    @Test void stateContentSeesTheStepAcceptedByTheSameEvent() throws Exception {
        step(4016312).setState(QUEST_STATE_FINISHED);
        step(4016313).setState(QUEST_STATE_FINISHED);
        manager.addQuest(4016314);
        drain();
        step(4016314).finish();
        drain();
        assertEquals(QUEST_STATE_FINISHED, step(4016315).getState());
        assertEquals(QUEST_STATE_UNFINISHED, step(4016316).getState());
    }
}
