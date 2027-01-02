package io.grasscutter.protocol48;

import static emu.grasscutter.game.quest.enums.QuestState.*;
import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.MainQuestData;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.data.excels.dungeon.DungeonData;
import emu.grasscutter.data.excels.quest.QuestData;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.game.quest.*;
import emu.grasscutter.game.quest.enums.*;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.scripts.ScriptLoader;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.event.player.PlayerTeleportEvent.TeleportType;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.game.props.ElementType;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;

class FairyTalesQuestTest extends FairyTalesGiftBoxFixture {
    private static final Gson JSON = new Gson();
    private static final Deque<Runnable> RESTORE = new ArrayDeque<>();
    private static final Set<Integer> PARENTS = new TreeSet<>(Set.of(40162,40163,40164,40165));
    private QuestManager manager;

    private static <K,V> void install(Map<K,V> map, K key, V value) {
        var old = map.put(key, value);
        RESTORE.push(() -> {
            if (old == null) map.remove(key);
            else map.put(key, old);
        });
    }

    @BeforeAll static void load() throws Exception {
        if (ScriptLoader.getEngine() == null) ScriptLoader.init();
        for (int id = 79060; id <= 79082; id++) PARENTS.add(id);
        try (var reader = new JsonReader(Files.newBufferedReader(
                Path.of("resources/ExcelBinOutput/QuestExcelConfigData.json")))) {
            reader.beginArray();
            var rows = new ArrayList<QuestData>();
            while (reader.hasNext()) {
                QuestData row = JSON.fromJson(reader, QuestData.class);
                if (!PARENTS.contains(row.getMainId())) continue;
                install(GameData.getQuestDataMap(), row.getId(), row);
                FairyTalesQuest48.normalize(row);
                for (var c : row.getAcceptCond()) install(GameData.getBeginCondQuestMap(), c.asKey(), new ArrayList<>());
                rows.add(row);
            }
            rows.forEach(QuestData::onLoad);
        }
        for (int id : PARENTS) {
            var parent = JSON.fromJson(Files.readString(Path.of("resources/BinOutput/Quest/" + id + ".json")),
                    MainQuestData.class);
            install(GameData.getMainQuestDataMap(), id, parent);
            if (parent.getTalks() != null)
                for (var talk : parent.getTalks()) install(GameData.getQuestTalkMap(), talk.getId(), id);
            parent.onLoad();
            var bindings = ScriptLoader.getEngine().createBindings();
            var script = ScriptLoader.getScript("Quest/Share/Q" + id + "ShareConfig.lua");
            assertNotNull(script);
            ScriptLoader.eval(script, bindings);
            ScriptLoader.getSerializer().toMap(TeleportData.class, bindings.get("quest_data"))
                    .forEach((key, row) -> install(GameData.getTeleportDataMap(), Integer.valueOf(key), row));
            ScriptLoader.getSerializer().toMap(RewindData.class, bindings.get("rewind_data"))
                    .forEach((key, row) -> install(GameData.getRewindDataMap(), Integer.valueOf(key), row));
        }
        for (int id : new int[] {1005, 2670, 1054, 1069, 1075, 30554, 30557, 30568, 30569, 30572, 30573, 30619, 21467, 2661, 21448})
            install(GameData.getNpcDataMap(), id, new NpcData());
        // Use the actual speaker list rather than feeding a synthetic completed talk.
        var talks = JsonParser.parseString(Files.readString(Path.of("resources/BinOutput/Quest/40162.json")))
                .getAsJsonObject().getAsJsonArray("talks");
        for (var row : talks) {
            var talk = JSON.fromJson(row, TalkConfigData.class);
            if (talk.getId() != 4016203) continue;
            talk.onLoad();
            install(GameData.getTalkConfigDataMap(), talk.getId(), talk);
        }
        // Read the installed gadget types. Non-worktop models cannot supply a menu.
        try (var reader = new JsonReader(Files.newBufferedReader(
                Path.of("resources/ExcelBinOutput/GadgetExcelConfigData.json")))) {
            reader.beginArray();
            while (reader.hasNext()) {
                GadgetData data = JSON.fromJson(reader, GadgetData.class);
                int id = data.getId();
                if (id >= 70293150 && id <= 70293540 || id >= 70711613 && id <= 70711642
                        || id == 70950037 || id == 70331145 || id == 70290406)
                    install(GameData.getGadgetDataMap(), id, data);
            }
        }
        for (int[] domain : new int[][] {{1206,20221},{1208,20223},{1209,20220}})
            install(GameData.getDungeonDataMap(), domain[0], JSON.fromJson(
                    "{\"id\":" + domain[0] + ",\"sceneId\":" + domain[1] + "}", DungeonData.class));
        for (int i=0; i<3; i++) {
            install(GameData.getItemDataMap(),121007+i,JSON.fromJson("{\"id\":" + (121007+i)
                    + ",\"gadgetId\":" + (70711631+i) + ",\"itemType\":\"ITEM_MATERIAL\","
                    + "\"materialType\":\"MATERIAL_QUEST\"}",ItemData.class));
        }
    }

    @AfterAll static void unload() { RESTORE.forEach(Runnable::run); }

    @BeforeEach void quests() throws Exception {
        var server = allocate(GameServer.class);
        set(server, GameServer.class, "questSystem", new QuestSystem(server));
        new GameSession(server) {
            @Override public void send(BasePacket packet) { host.sendPacket(packet); }
        }.setPlayer(host);
        host.activities = null;
        var scenes = new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<Scene>();
        scenes.put(100, scene);
        set(host.getWorld(), World.class, "scenes", scenes);
        var meta = new emu.grasscutter.scripts.data.SceneMeta();
        meta.blocks = Map.of();
        set(scene.getScriptManager(), emu.grasscutter.scripts.SceneScriptManager.class, "scene", scene);
        set(scene.getScriptManager(), emu.grasscutter.scripts.SceneScriptManager.class, "meta", meta);
        set(scene, Scene.class, "fairyTalesGiftBoxes", null);
        set(scene, Scene.class, "fairyTalesQuests", FairyTalesQuestScene48.forScene(scene));
        assertNotNull(scene.getFairyTalesQuests());
        manager = host.getQuestManager();
        for (int id : PARENTS) {
            manager.getMainQuests().put(id, new GameMainQuest(host, id) {
                @Override public void save() {}
            });
        }
    }

    @AfterEach void drain() throws Exception {
        if (manager == null) return;
        var field = QuestManager.class.getDeclaredField("pendingEvents");
        field.setAccessible(true);
        for (int i=0; i<100; i++) {
            var future = (CompletableFuture<?>) field.get(manager);
            future.get(5, TimeUnit.SECONDS);
            if (field.get(manager) == future) return;
        }
        fail("Quest queue did not settle");
    }

    GameQuest activate(int id) {
        var q = manager.getQuestById(id);
        assertNotNull(q);
        q.setState(QUEST_STATE_UNFINISHED);
        return q;
    }

    FairyTalesQuestScene48.Operator operator() {
        scene.onTick();
        return scene.getEntities().values().stream().filter(FairyTalesQuestScene48.Operator.class::isInstance)
                .map(FairyTalesQuestScene48.Operator.class::cast).findFirst().orElse(null);
    }

    @Test void embeddedPositionsAndMultiplePoints() {
        assertNull(QuestPoint48.parse(100, "[3_1:1,2,3]"));
        assertNull(QuestPoint48.parse(100, "[100_1:1,NaN,3]"));
        assertNull(QuestPoint48.parse(100, "[100_1:1,2]"));
        assertNull(QuestPoint48.transmit(4016323, 3));
        assertNull(QuestPoint48.transmit(7906254, 1));
        assertEquals(QuestPoint48.transmit(7906254, 7).pos().getX(),
                QuestPoint48.transmit(7906254, 0).pos().getX());
        assertEquals(589, Math.round(QuestPoint48.transmit(4016202, 0).pos().getY()));
        assertEquals(682, Math.round(QuestPoint48.transmit(4016323, 1).pos().getY()));
        assertEquals(541, Math.round(QuestPoint48.transmit(4016323, 2).pos().getY()));
        assertEquals(20220, QuestPoint48.transmit(4016415, 1).scene());
        assertEquals(8, GameData.getTeleportDataMap().get(4016415).getTransmit_points_enter_dungeon().size());
    }

    @Test void npcsFollowQuestAndAreNotDuplicated() throws Exception {
        var step = activate(4016305);
        host.getPosition().set(161,408,39);
        scene.onTick();
        var recovery = scene.getFairyTalesQuests();
        var npc = recovery.resolveNpc(host, 40163, 4016305, 2670);
        assertNotNull(npc);
        assertEquals(40163, npc.toProto().getNpc().getParentQuestId());
        assertEquals(2670, npc.toProto().getNpc().getNpcId());
        assertSame(npc, recovery.resolveNpc(host, 40163, 4016305, 2670));
        assertNull(recovery.resolveNpc(host, 40162, 4016305, 2670));
        assertNull(recovery.resolveNpc(host, 40163, 4016305, 30557));
        assertEquals(1, scene.getEntities().values().stream().filter(EntityNPC.class::isInstance).count());
        var appearance = host.sent.stream().filter(p -> p.getOpcode() == 21014).findFirst().orElseThrow();
        var payload = child(child(UnknownFieldSet.parseFrom(appearance.getData()), 8), 12);
        assertEquals(2670, number(payload, 1));
        assertEquals(40163, number(payload, 3));
        step.setState(QUEST_STATE_FINISHED);
        scene.onTick();
        assertNull(scene.getEntityById(npc.getId()));
        assertNull(recovery.resolveNpc(host, 40163, 4016305, 2670));
    }

    private FairyTalesQuestScene48.Operator retryMenu() {
        for (int i = 0; i < 4; i++) scene.onTick();
        var menus = gadgets(70950037).stream().filter(g ->
                g.toProto().getGadget().getWorktop().getOptionListList().equals(List.of(1085))).toList();
        assertEquals(1, menus.size());
        return (FairyTalesQuestScene48.Operator) menus.get(0);
    }

    private void assertCondition(BasePacket packet, int field, int id) throws Exception {
        assertEquals(20072, packet.getOpcode());
        var entry = UnknownFieldSet.parseFrom(packet.getData()).getField(field);
        assertEquals(1, entry.getLengthDelimitedList().size());
        var in = entry.getLengthDelimitedList().get(0).newCodedInput();
        assertEquals(id, in.readUInt32());
        assertTrue(in.isAtEnd());
    }

    @Test void loginDefersStationRecoveryUntilClientFinishesLua() throws Exception {
        var active = activate(4016304);
        var event = scene.getFairyTalesQuests();
        host.getPosition().set(-3.331f,390.073f,58.523f);
        host.sent.clear();
        event.beginLoading(host);
        host.setSceneLoadState(Player.SceneLoadState.LOADED);
        for (int i=0; i<6; i++) scene.onTick();
        // Scene.onTick still broadcasts the independent scene clock at tick zero.
        assertTrue(host.sent.stream().allMatch(p -> p.getOpcode() == Protocol48.opcode("SceneTimeNotify")),
                () -> host.sent.stream().map(BasePacket::getOpcode).toList().toString());
        assertFalse(event.retry(host, 4016304));
        assertNull(event.resolveNpc(host, 40163, 4016304, 2670));
        assertEquals(1, scene.getEntities().size());
        event.finishLoading(host);
        scene.onTick();
        assertNotNull(event.resolveNpc(host, 40163, 4016304, 2670));
        assertTrue(host.sent.stream().anyMatch(p -> p.getOpcode() == 22545));
        assertEquals(QUEST_STATE_UNFINISHED, active.getState());
    }

    @Test void forestReloadAndRetryWaitForPaimonsActualTalk() throws Exception {
        var step = activate(4016203);
        step.setStartTime(123);
        step.setAcceptTime(118);
        host.getPosition().set(QuestPoint48.transmit(4016202, 1).pos());
        host.setSceneLoadState(Player.SceneLoadState.NONE);
        scene.onTick();
        assertEquals(1, scene.getEntities().size());
        host.setSceneLoadState(Player.SceneLoadState.LOADED);
        host.sent.clear();
        scene.onTick();
        assertCondition(host.sent.stream().filter(p -> p.getOpcode() == 20072).findFirst().orElseThrow(), 9, 4016203);
        assertEquals(4016203, number(child(message(22545), 4), 1));
        assertEquals(2, number(child(message(22545), 4), 2));
        var recovery = scene.getFairyTalesQuests();
        var paimon = recovery.resolveNpc(host, 40162, 4016203, 1005);
        assertNotNull(paimon);
        assertEquals(40162, paimon.toProto().getNpc().getParentQuestId());
        assertEquals(-438.351, paimon.getPosition().getX(), 0.001);
        assertSame(paimon, recovery.speaker(host, 4016203));
        assertNull(recovery.speaker(host, 4016204));
        var retry = retryMenu();
        host.sent.clear();
        assertFalse(retry.select(host, 7));
        var click = UnknownFieldSet.newBuilder().mergeVarintField(12, retry.getId()).mergeVarintField(10, 1085);
        router.handle(session, 25393, new byte[0], click.build().toByteArray());
        drain();
        assertNull(scene.getEntityById(retry.getId()));
        assertFalse(retry.select(host, 1085));
        var updates = host.sent.stream().filter(p -> p.getOpcode() == 20072).toList();
        assertEquals(2, updates.size());
        assertCondition(updates.get(0), 3, 4016203);
        assertCondition(updates.get(1), 9, 4016203);
        assertEquals(paimon.getId(), number(child(message(21014), 8), 2));
        assertEquals(QUEST_STATE_UNFINISHED, step.getState());
        assertEquals(123, step.getStartTime());
        assertEquals(118, step.getAcceptTime());
        assertTrue(step.getMainQuest().getTalks().isEmpty());
        assertEquals(QUEST_STATE_UNSTARTED, manager.getQuestById(4016205).getState());
        var request = UnknownFieldSet.newBuilder().mergeVarintField(7, avatar.getId())
                .mergeVarintField(8, 4016203).build();
        router.handle(session, 4726, new byte[0], request.toByteArray());
        drain();
        assertEquals(4016203, number(message(5675), 3));
        assertTrue(step.getMainQuest().getTalks().containsKey(4016203));
        assertEquals(QUEST_STATE_FINISHED, step.getState());
        assertEquals(QUEST_STATE_UNFINISHED, manager.getQuestById(4016205).getState());
        scene.onTick();
        assertNull(scene.getEntityById(paimon.getId()));
    }

    @Test void platformAndHookRearmWithoutCompletingPlotOrMovingTrain() throws Exception {
        var step = activate(4016322);
        host.getPosition().set(37.365f, 390.271f, -341.008f);
        var menu = retryMenu();
        var train = parkedTrain();
        var sceneQuest = scene.getFairyTalesQuests();
        var nilou = sceneQuest.resolveNpc(host, 40163, 4016322, 2670);
        assertSame(nilou, sceneQuest.resolveNpc(host, 40163, 0, 1054));
        assertEquals(0, nilou.toProto().getMotionInfo().getRefId());
        assertEquals(38.401f, nilou.getPosition().getX(), 0.001);
        assertNotNull(sceneQuest.resolveNpc(host, 40163, 4016322, 2661));
        assertNotNull(sceneQuest.resolveNpc(host, 40163, 4016322, 30568));
        assertTrue(menu.select(host, 1085));
        var next = retryMenu();
        host.getPosition().set(26.492f, 392.6f, -353.057f);
        assertFalse(next.select(host, 1085));
        var hook = retryMenu();
        assertNull(scene.getEntityById(next.getId()));
        assertTrue(hook.select(host, 1085));
        drain();
        assertSame(train, parkedTrain());
        assertEquals(QUEST_STATE_UNFINISHED, step.getState());
        assertEquals(QUEST_STATE_UNSTARTED, manager.getQuestById(4016321).getState());
        var plot = UnknownFieldSet.newBuilder().mergeVarintField(8, 1).mergeVarintField(11, 4)
                .mergeVarintField(12, 4016322).build();
        router.handle(session, 555, new byte[0], plot.toByteArray());
        drain();
        assertEquals(QUEST_STATE_FINISHED, step.getState());
        assertEquals(QUEST_STATE_UNFINISHED, manager.getQuestById(4016321).getState());
        scene.onTick();
        assertSame(train, parkedTrain());
        assertNull(scene.getEntityById(nilou.getId()));
        assertFalse(hook.select(host, 1085));
        assertEquals(train.getId(), sceneQuest.resolveNpc(host, 40163, 4016321, 2670)
                .toProto().getMotionInfo().getRefId());
    }

    @Test void anotherTalkRearmsOnlyOnReentryAndDiscardsStaleButtons() throws Exception {
        var quest = activate(4016305);
        host.getPosition().set(161, 408, 39);
        var menu = retryMenu();
        host.sent.clear();
        for (int i = 0; i < 12; i++) scene.onTick();
        assertTrue(host.sent.stream().noneMatch(p -> p.getOpcode() == 20072 || p.getOpcode() == 22545));
        host.getPosition().addX(15);
        scene.onTick();
        assertCondition(host.sent.stream().filter(p -> p.getOpcode() == 20072).findFirst().orElseThrow(), 3, 4016305);
        assertNull(scene.getEntityById(menu.getId()));
        assertFalse(scene.getFairyTalesQuests().retry(host, 4016305));
        host.getPosition().addX(-15);
        assertFalse(menu.select(host, 1085));
        scene.onTick();
        assertTrue(scene.getFairyTalesQuests().retry(host, 4016305));
        var newMenu = retryMenu();
        quest.setState(QUEST_STATE_FINISHED);
        assertFalse(scene.getFairyTalesQuests().retry(host, 4016305));
        assertFalse(newMenu.select(host, 1085));
        scene.onTick();
        assertNull(scene.getEntityById(newMenu.getId()));
    }

    @Test void realLuaKeyFlowsThroughWorktopAndAcceptsNextTalk() throws Exception {
        var q = activate(4016306);
        host.getPosition().set(161,408,39);
        var top = operator();
        assertNotNull(top);
        assertEquals(610001001, top.getGroupId());
        assertSame(top, operator());
        assertFalse(top.select(host, 99));
        host.getPosition().addY(8);
        assertFalse(top.select(host, 1117));
        host.getPosition().addY(-8);
        var spring = gadgets(70293370).get(0);
        spring.damage(3, 0, ElementType.None);
        assertSame(top, operator());
        spring.damage(3, avatar.getId(), ElementType.None);
        assertFalse(top.select(host, 1117));
        for (int i = 0; i < 2; i++) assertTrue(operator().select(host, 1117));
        assertEquals(QUEST_STATE_UNFINISHED, q.getState());
        top = operator();
        assertEquals(1, gadgets(70293190).size());
        assertFalse(top.select(host, 1117));
        var request = UnknownFieldSet.newBuilder().mergeVarintField(12,top.getId()).mergeVarintField(10,324).build();
        router.handle(session, 25393, new byte[0], request.toByteArray());
        drain();
        assertEquals(QUEST_STATE_FINISHED, q.getState());
        assertEquals(QUEST_STATE_UNFINISHED, manager.getQuestById(4016327).getState());
        assertFalse(top.select(host, 324));
        assertEquals(1,host.getPlayerProgress().getCurrentProgress("4016306"));
        assertNull(operator());
    }

    private List<EntityGadget> gadgets(int id) {
        return scene.getEntities().values().stream().filter(EntityGadget.class::isInstance)
                .map(EntityGadget.class::cast).filter(g -> g.getGadgetId() == id).toList();
    }

    private static final Position TRACK = new Position(24.672f,390,-338.584f);

    private EntityGadget parkedTrain() {
        assertEquals(1, gadgets(70711628).size());
        var train = gadgets(70711628).get(0);
        assertTrue(TRACK.computeDistance(train.getPosition()) < 0.001);
        assertEquals(-7.17f, train.toProto().getMotionInfo().getRot().getY(), 0.05f);
        assertFalse(train.isInteractEnabled());
        assertEquals(0, train.getState());
        return train;
    }

    private EntityGadget coupledRear(EntityGadget front) {
        var cars = gadgets(70293196);
        assertEquals(1, cars.size());
        var rear = cars.get(0);
        assertNotEquals(front.getId(), rear.getId());
        assertEquals(front.getConfigId() + 1, rear.getConfigId());
        assertEquals(front.getGroupId(), rear.getGroupId());
        assertEquals(front.getState(), rear.getState());
        assertFalse(rear.isInteractEnabled());
        assertTrue(front.getRotation().equal3d(rear.getRotation()));
        assertTrue(front.getPosition().computeDistance(rear.getPosition()) < 0.001,
                "The meshes share a pivot, not the 14.59 m hook offset");
        return rear;
    }

    @Test void carriageAndPlatformPlotKeepTheSameParkedBody() throws Exception {
        var q = activate(4016320);
        host.getPosition().set(32.826f,390.27f,-351.772f);
        scene.onTick();
        var body = parkedTrain();
        var rear = coupledRear(body);
        var coupler = gadgets(70293480).get(0);
        assertEquals(392.6f, coupler.getPosition().getY(), 0.001);
        assertEquals(26.492, coupler.getPosition().getX(), 0.001);
        assertEquals(-353.057, coupler.getPosition().getZ(), 0.001);
        assertTrue(coupler.getPosition().computeDistance(rear.getPosition()) > 14);
        assertEquals(1, coupler.onClientExecuteRequest(0, 0, 0)); // too far from the hook
        var lower = (FairyTalesQuestScene48.Operator) gadgets(70950037).stream()
                .filter(g -> g.getGroupId() == 0).findFirst().orElseThrow();
        assertFalse(lower.select(host, 7));
        assertTrue(lower.select(host, 324));
        drain();
        assertEquals(QUEST_STATE_FINISHED,q.getState());
        assertEquals(QUEST_STATE_UNFINISHED,manager.getQuestById(4016322).getState());
        assertNull(operator());
        assertSame(body, parkedTrain());
        assertSame(rear, coupledRear(body));
        assertTrue(gadgets(70293480).isEmpty());
        manager.queueEvent(QuestContent.QUEST_CONTENT_FINISH_PLOT, 4016322, 0);
        drain();
        assertEquals(QUEST_STATE_UNFINISHED, manager.getQuestById(4016321).getState());
        assertNotNull(operator());
        assertSame(body, parkedTrain());
        assertSame(rear, coupledRear(body));
        assertEquals(1, gadgets(70293478).size());
        var conductor = scene.getFairyTalesQuests().resolveNpc(host,40163,4016321,30573);
        assertNotNull(conductor);
        assertEquals(30573, conductor.getEntityTypeId());
    }

    @Test void couplerRejectsMismatchedAndRepeatedGadgetRequests() throws Exception {
        var q = activate(4016320);
        host.getPosition().set(26.492f,392,-353.057f);
        scene.onTick();
        var hook = gadgets(70293480).get(0);
        var req = GadgetInteractReq.newBuilder().setGadgetEntityId(hook.getId());
        hook.onInteract(host, req.setGadgetId(70293478).build());
        drain();
        assertEquals(QUEST_STATE_UNFINISHED, q.getState());
        var fields = UnknownFieldSet.newBuilder().mergeVarintField(8,hook.getId())
                .mergeVarintField(7,hook.getGadgetId()).build();
        router.handle(session, 1214, new byte[0], fields.toByteArray());
        drain();
        assertEquals(QUEST_STATE_FINISHED, q.getState());
        assertEquals(1, hook.onClientExecuteRequest(0, 0, 0));
        assertEquals(1, host.getPlayerProgress().getCurrentProgress("4016320"));
    }

    // Deterministic scene clock and transfer boundaries, no real teleport or waiting in tests.
    private static class TrainWorld extends World {
        long now;
        int transfers, boardings;
        boolean reject;
        TrainWorld() { super((Player) null); }
        @Override public long getWorldTime() { return now; }
        @Override public boolean transferPlayerToScene(Player player, int sceneId, TeleportType type,
                                                       DungeonData dungeon, Position pos) {
            assertEquals(100, sceneId);
            if (reject) return false;
            if (type == TeleportType.COMMAND) boardings++;
            else transfers++;
            player.getPosition().set(pos);
            return true;
        }
    }

    private TrainWorld trainWorld() throws Exception {
        var world = allocate(TrainWorld.class);
        set(world, World.class, "host", host);
        set(world, World.class, "entity", host.getWorld().getEntity());
        set(world, World.class, "scenes", host.getWorld().getScenes());
        set(scene, Scene.class, "world", world);
        host.setWorld(world);
        host.getPosition().set(34.6f,390.27f,-337);
        return world;
    }

    private FairyTalesQuestScene48.Operator station(int config) {
        scene.onTick();
        return (FairyTalesQuestScene48.Operator) gadgets(70950037).stream()
                .filter(g -> g.getConfigId() == config).findFirst().orElseThrow();
    }

    // Read the actual outbound 4.8 appearance notifications, including ordering and references.
    private void checkTrainPackets(EntityGadget lead, boolean moving) throws Exception {
        var rear = coupledRear(lead);
        var cars = new LinkedHashSet<Integer>();
        var seats = new HashMap<Integer, Float>();
        boolean playerAttached = false;
        for (var packet : host.sent) {
            if (packet.getOpcode() == 24078) {
                var move = UnknownFieldSet.parseFrom(packet.getData());
                if (number(move, 9) == avatar.getId() && number(child(move, 11), 7) == lead.getId()) {
                    assertEquals(Set.of(lead.getId(), rear.getId()), cars);
                    playerAttached = true;
                }
            }
            if (packet.getOpcode() != 21014) continue;
            var entries = UnknownFieldSet.parseFrom(packet.getData()).getField(8).getLengthDelimitedList();
            boolean carsReady = cars.size() == 2;
            for (var bytes : entries) {
                var entity = UnknownFieldSet.parseFrom(bytes);
                int id = (int) number(entity, 2);
                if (id == lead.getId() || id == rear.getId()) {
                    assertTrue(cars.add(id));
                    var car = id == lead.getId() ? lead : rear;
                    var gadget = child(entity, 13);
                    assertEquals(car.getGadgetId(), number(gadget, 1));
                    assertEquals(car.getConfigId(), number(gadget, 3));
                    assertEquals(moving, gadget.hasField(23));
                    if (moving) {
                        var platform = child(gadget, 23);
                        assertEquals(1500, number(platform, 4));
                        assertEquals(3, number(platform, 13));
                        var points = child(platform, 15).getField(1).getLengthDelimitedList();
                        assertEquals(2, points.size());
                        for (int i = 0; i < 2; i++) {
                            var point = UnknownFieldSet.parseFrom(points.get(i));
                            float dz = rear.getPosition().getZ() - lead.getPosition().getZ();
                            float z = i == 0 ? TRACK.getZ() : 56.939f;
                            assertEquals(z + (car == rear ? dz : 0), Float.intBitsToFloat(
                                    child(point, 1).getField(3).getFixed32List().get(0)), 0.001);
                            assertEquals(lead.getRouteConfig().toProto().getRoute().getRoutePoints(i).getVelocity(),
                                    Float.intBitsToFloat(point.getField(11).getFixed32List().get(0)), 0.001);
                        }
                    }
                } else if (entity.hasField(12)) {
                    var npc = child(entity, 12);
                    var motion = child(entity, 4);
                    if (number(motion, 7) != lead.getId()) continue;
                    assertTrue(carsReady);
                    assertEquals(moving, playerAttached);
                    assertEquals(40163, number(npc, 3));
                    assertEquals(42, number(motion, 4));
                    assertNull(seats.put((int) number(npc, 1), Float.intBitsToFloat(
                            child(motion, 6).getField(3).getFixed32List().get(0))));
                }
            }
        }
        assertEquals(Set.of(lead.getId(), rear.getId()), cars);
        assertEquals(Map.of(2670, -12.46f, 2661, -13.4f), seats);
    }

    @Test void trainAppearanceOrdersBothCarsPlayerAndTwoUniqueSeats() throws Exception {
        trainWorld();
        activate(4016303);
        var platform = station(105050);
        checkTrainPackets(parkedTrain(), false);
        host.sent.clear();
        assertTrue(platform.select(host, 77));
        checkTrainPackets(gadgets(70293195).get(0), true);
        var recovery = scene.getFairyTalesQuests();
        for (var ids : new int[][] {{2670,1054}, {2661,1069}}) {
            var npc = recovery.resolveNpc(host, 40163, 4016303, ids[0]);
            assertNotNull(npc);
            assertSame(npc, recovery.resolveNpc(host, 40163, 4016303, ids[1]));
            assertEquals(ids[0], npc.toProto().getNpc().getNpcId());
        }
    }

    private int requestActor(int parent, int step, int npc, int sceneId) throws Exception {
        host.sent.clear();
        var info = UnknownFieldSet.newBuilder().mergeVarintField(2, npc).mergeVarintField(10, sceneId)
                .mergeVarintField(12, 88).build();
        var req = UnknownFieldSet.newBuilder().mergeVarintField(1, parent).mergeVarintField(3, step)
                .mergeLengthDelimitedField(11, info.toByteString()).build();
        router.handle(session, 28900, new byte[0], req.toByteArray());
        var reply = message(27574);
        assertEquals(88, number(child(reply, 5), 12));
        if (number(reply, 2) != 0) return -1;
        return (int) number(reply, 1);
    }

    @Test void movingTrainRestoresMissingActorsAndBindsBothClientAliases() throws Exception {
        var world = trainWorld();
        var quest = activate(4016303);
        assertTrue(station(105050).select(host, 77));
        var train = gadgets(70293195).get(0);
        var recovery = scene.getFairyTalesQuests();
        var nilou = recovery.resolveNpc(host, 40163, 4016303, 2670);
        var kirara = recovery.resolveNpc(host, 40163, 4016303, 2661);
        assertNotEquals(nilou.getId(), kirara.getId());
        assertEquals(nilou.getId(), requestActor(40163, 4016303, 2670, 100));
        assertEquals(nilou.getId(), requestActor(40163, 0, 1054, 0));
        assertEquals(kirara.getId(), requestActor(40163, 4016303, 1069, 100));
        assertEquals(-1, requestActor(40162, 4016303, 2661, 100));
        assertEquals(-1, requestActor(40163, 4016303, 2661, 3));
        assertEquals(-1, requestActor(40163, 4016303, 1005, 100));
        world.now = 2500;
        host.sent.clear();
        scene.onTick();
        assertCondition(host.sent.stream().filter(p -> p.getOpcode() == 20072).findFirst().orElseThrow(), 9, 4016303);
        var seen = new HashSet<Integer>();
        for (var bytes : message(21014).getField(8).getLengthDelimitedList()) {
            var actor = UnknownFieldSet.parseFrom(bytes);
            if (number(child(actor, 4), 7) != train.getId()) continue;
            assertEquals(40163, number(child(actor, 12), 3));
            seen.add((int) number(child(actor, 12), 1));
        }
        assertEquals(Set.of(2670, 2661), seen);
        scene.removeEntity(kirara);
        host.sent.clear();
        world.now += 1000;
        scene.onTick();
        assertSame(kirara, scene.getEntityById(kirara.getId()));
        assertEquals(kirara.getId(), number(child(message(21014), 8), 2));
        assertRideMotion(kirara, train, 42);
        assertTrue(host.sent.stream().noneMatch(p -> p.getOpcode() == 20072));
        host.sent.clear();
        assertTrue(recovery.retry(host, 4016303));
        var restored = message(21014).getField(8).getLengthDelimitedList();
        assertEquals(2, restored.size());
        for (var entry : restored)
            assertEquals(train.getId(), number(child(UnknownFieldSet.parseFrom(entry), 4), 7));
        assertFalse(recovery.retry(host, 4016322));
        assertEquals(QUEST_STATE_UNFINISHED, quest.getState());
        assertEquals(1, world.boardings);
        assertEquals(0, world.transfers);
    }

    @Test void departureStartsRouteAutomaticallyAndFinishesOnlyOnArrival() throws Exception {
        var world = trainWorld();
        var q = activate(4016321);
        var station = station(0);
        parkedTrain();
        assertEquals(List.of(1337), station.toProto().getGadget().getWorktop().getOptionListList());
        assertFalse(station.select(host, 7));
        assertTrue(station.select(host, 1337));
        drain();
        assertEquals(QUEST_STATE_FINISHED, q.getState());
        assertFalse(station.select(host, 1337));
        scene.onTick();
        var ride = manager.getQuestById(4016303);
        assertEquals(QUEST_STATE_UNFINISHED, ride.getState());
        assertTrue(gadgets(70711628).isEmpty());
        assertTrue(gadgets(70950037).isEmpty());
        var train = gadgets(70293195).get(0);
        assertEquals(201, train.getState());
        assertEquals(105001, train.getConfigId());
        var rear = coupledRear(train);
        assertEquals(392.68f, host.getPosition().getY(), 0.001);
        var passenger = scene.getFairyTalesQuests().resolveNpc(host,40163,4016303,2670);
        assertNotNull(passenger);
        var secondPassenger = scene.getFairyTalesQuests().resolveNpc(host,40163,4016303,2661);
        assertNotNull(secondPassenger);
        assertEquals(2, scene.getEntities().values().stream().filter(EntityNPC.class::isInstance)
                .filter(e -> e.toProto().getMotionInfo().getRefId() == train.getId()).count());
        var motion = passenger.toProto().getMotionInfo();
        assertEquals(42, motion.getStateValue());
        var otherMotion = secondPassenger.toProto().getMotionInfo();
        assertEquals(42, otherMotion.getStateValue());
        assertEquals(train.getId(), otherMotion.getRefId());
        assertEquals(0.996f, otherMotion.getRefPos().getX(), 0.001);
        assertEquals(-13.4f, otherMotion.getRefPos().getZ(), 0.001);
        assertEquals(train.getId(), motion.getRefId());
        assertEquals(2.628f, motion.getRefPos().getY(), 0.001);
        assertEquals(-12.46f, motion.getRefPos().getZ(), 0.001);
        assertEquals(392.628f, passenger.getPosition().getY(), 0.001);
        assertTrue(passenger.getPosition().getX() > train.getPosition().getX());
        assertTrue(TRACK.computeDistance(train.getPosition()) < 0.001);
        var wire = UnknownFieldSet.parseFrom(Protocol48.outbound("SceneGadgetInfo",
                train.toProto().getGadget().toByteArray()));
        var platform = child(wire, 23);
        assertEquals(3, number(platform, 13));
        assertEquals(1, number(platform, 8));
        assertEquals(1, number(platform, 14));
        assertEquals(2, child(platform, 15).getField(1).getLengthDelimitedList().size());
        assertEquals(1500, number(platform, 4));
        for (int second=1; second<=62; second++) {
            world.now = 1500L + 1000L * second;
            host.sent.clear();
            scene.onTick();
            assertEquals(1, world.boardings);
            assertEquals(0, world.transfers);
            assertSame(rear, coupledRear(train));
            assertTrue(host.getPosition().computeDistance(train.getPosition()) < 11);
            if (second < 62) {
                assertSame(train, scene.getEntityById(train.getId()));
                assertEquals(QUEST_STATE_UNFINISHED, ride.getState());
                assertEquals(201, train.getState());
                assertRideMotion(passenger, train, 42);
                assertRideMotion(secondPassenger, train, 42);
                assertRideMotion(avatar, train, 2);
            }
            if (second == 31) {
                assertEquals(-140.8225f, train.getPosition().getZ(), 0.01);
                assertTrue(train.getPosition().computeDistance(passenger.getPosition()) < 13);
                assertTrue(passenger.getPosition().getZ() < -150);
                assertEquals(QUEST_STATE_UNFINISHED, ride.getState());
                assertEquals(0, world.transfers);
            }
        }
        drain();
        assertEquals(0, world.transfers);
        assertEquals(QUEST_STATE_FINISHED, ride.getState());
        assertEquals(QUEST_STATE_UNFINISHED, manager.getQuestById(4016304).getState());
        assertEquals(0, train.getState());
        assertNull(train.getRouteConfig());
        assertNull(rear.getRouteConfig());
        assertNull(scene.getEntityById(passenger.getId()));
        assertNull(scene.getEntityById(secondPassenger.getId()));
        assertTrue(new Position(-13.259f,390,56.939f).computeDistance(train.getPosition()) < 0.01);
        assertEquals(392.68f, host.getPosition().getY(), 0.001);
        assertEquals(0, number(movement(avatar),7));
        scene.onTick();
        assertSame(train, gadgets(70293195).get(0));
        assertSame(rear, coupledRear(train));
        assertTrue(gadgets(70711628).isEmpty());
        assertEquals(0, world.transfers);
        host.getPosition().addX(100);
        scene.onTick();
        assertTrue(gadgets(70293195).isEmpty());
        assertTrue(gadgets(70293196).isEmpty());
    }

    private UnknownFieldSet movement(GameEntity entity) throws Exception {
        for (var packet : host.sent) {
            if (packet.getOpcode() != 24078) continue;
            var move = UnknownFieldSet.parseFrom(packet.getData());
            if (number(move,9) == entity.getId()) return child(move,11);
        }
        fail("No 4.8 movement for entity " + entity.getId());
        return null;
    }

    private void assertRideMotion(GameEntity actor, EntityGadget train, int state) throws Exception {
        var motion = movement(actor);
        assertEquals(train.getId(), number(motion,7));
        assertEquals(state, number(motion,4));
        assertTrue(motion.hasField(6));
        assertEquals(actor.getPosition().getZ(), Float.intBitsToFloat(
                child(motion,1).getField(3).getFixed32List().get(0)), 0.001);
    }

    @Test void cityAndTransferStationUseTheirOwnPlatformAndArrival() throws Exception {
        var world = trainWorld();
        for (var row : new int[][] {{4016403,93001,4016404,40,512,256}, {4016440,94001,4016447,21,479,679}}) {
            var q = activate(row[0]);
            host.getPosition().set(row[4],390,row[5]);
            var platform = station(0);
            var body = parkedTrainAt(row[1]);
            assertTrue(Math.abs(body.getRotation().getY()) > 5);
            assertTrue(platform.select(host,1337));
            var train = gadgets(70293195).get(0);
            assertEquals(row[1],train.getConfigId());
            var rear = coupledRear(train);
            var start = world.now;
            for (int t=1;t<=row[3];t++) {
                world.now = start + 1500L + t*1000L;
                // No client movement reports. The server must keep the rider with the train.
                scene.onTick();
                assertSame(rear, coupledRear(train));
                if (t < row[3]) assertEquals(QUEST_STATE_UNFINISHED,q.getState());
            }
            drain();
            assertEquals(QUEST_STATE_FINISHED,q.getState());
            var end = row[0] == 4016403 ? new Position(439.327f,390,662.234f) : new Position(620.729f,390,702.303f);
            assertTrue(end.computeDistance(train.getPosition()) < 0.01);
            assertEquals(0, train.getState());
            assertSame(train, scene.getEntityById(train.getId()));
            assertTrue(train.getPosition().computeDistance(host.getPosition()) < 11);
            manager.getQuestById(row[2]).setState(QUEST_STATE_FINISHED);
        }
        assertEquals(2,world.boardings);
        assertEquals(0,world.transfers);
    }

    private EntityGadget parkedTrainAt(int config) {
        var train = gadgets(70711628).get(0);
        assertEquals(config, train.getConfigId());
        assertEquals(390, train.getPosition().getY(), 0.001);
        return train;
    }

    @Test void restoredRideProvidesBoardingAndHandlesMissingCarriageCollision() throws Exception {
        var world = trainWorld();
        var quest = activate(4016303);
        var board = station(105050);
        assertEquals(610001105, board.getGroupId());
        assertTrue(board.select(host,77));
        assertFalse(board.select(host,77));
        var initial = host.getPosition().clone();
        var train = gadgets(70293195).get(0);
        for (int second=1;second<=64;second++) {
            world.now = second*1000L;
            // Reproduce the v159 early exit, including the ninth-second report.
            if (second <= 15) host.getPosition().set(initial);
            if (second == 31) host.getPosition().addY(-8);
            scene.onTick();
            assertEquals(0,world.transfers);
            assertTrue(train.getPosition().computeDistance(host.getPosition()) < 11);
            if (second < 64) {
                assertEquals(QUEST_STATE_UNFINISHED,quest.getState());
                assertSame(train,scene.getEntityById(train.getId()));
            }
        }
        drain();
        assertEquals(1,world.boardings);
        assertEquals(QUEST_STATE_FINISHED,quest.getState());
        assertEquals(1,host.getPlayerProgress().getCurrentProgress("4016303"));
    }

    @Test void changingTheClockOrLockingTimeCannotSkipTheRoute() throws Exception {
        var world = trainWorld();
        var quest = activate(4016303);
        assertTrue(station(105050).select(host,77));
        var train = gadgets(70293195).get(0);
        world.now += 120000;
        scene.onTick();
        set(world, World.class, "timeLocked", true);
        host.sent.clear();
        scene.onTick();
        assertEquals(number(movement(train), 4), number(movement(coupledRear(train)), 4));
        drain();
        assertEquals(QUEST_STATE_UNFINISHED,quest.getState());
        assertSame(train,scene.getEntityById(train.getId()));
        assertEquals(0,world.transfers);
        assertEquals(1,world.boardings);
    }

    @Test void boardingFailureAndLeavingTheRouteDoNotFinishTheQuest() throws Exception {
        var world = trainWorld();
        var q = activate(4016303);
        world.reject = true;
        assertFalse(station(105050).select(host,77));
        assertTrue(gadgets(70293195).isEmpty());
        assertTrue(gadgets(70293196).isEmpty());
        world.reject = false;
        assertTrue(station(105050).select(host,77));
        host.getPosition().set(350,540,220);
        world.now = 12000;
        scene.onTick();
        drain();
        assertEquals(0,world.transfers);
        assertEquals(QUEST_STATE_UNFINISHED,q.getState());
        assertTrue(gadgets(70293195).isEmpty());
        assertTrue(gadgets(70293196).isEmpty());
        assertTrue(gadgets(70711628).isEmpty());
    }

    @Test void midSeaSaveCanReboardOnlyAlongTheRoute() throws Exception {
        var world = trainWorld();
        var quest = activate(4016303);
        host.getPosition().set(5.7f,392,-141);
        var recovery = operator();
        assertNotNull(recovery);
        assertTrue(gadgets(70711628).isEmpty());
        assertTrue(recovery.select(host,77));
        assertEquals(1,gadgets(70293195).size());
        assertEquals(0,world.transfers);
        host.setSceneLoadState(Player.SceneLoadState.NONE);
        scene.onTick();
        assertTrue(gadgets(70293195).isEmpty());
        assertTrue(gadgets(70293196).isEmpty());
        host.setSceneLoadState(Player.SceneLoadState.LOADED);
        host.getPosition().set(100,392,-141);
        assertNull(operator());
        assertEquals(QUEST_STATE_UNFINISHED, quest.getState());
    }

    @Test void windingClockLeadsToGlueBeforeCaptain() throws Exception {
        var quest = activate(4016325);
        host.getPosition().set(361,538,204);
        for (int i=0;i<3;i++) {
            scene.onTick();
            var spring = gadgets(70293370).get(0);
            spring.damage(1,avatar.getId(),ElementType.None);
            spring.damage(1,avatar.getId(),ElementType.None);
        }
        scene.onTick();
        assertTrue(gadgets(70293370).isEmpty());
        assertEquals(QUEST_STATE_UNFINISHED,quest.getState());
        gadgets(70293340).get(0).damage(1,avatar.getId(),ElementType.None);
        drain();
        assertEquals(QUEST_STATE_FINISHED,quest.getState());
        assertEquals(QUEST_STATE_UNFINISHED,manager.getQuestById(4016326).getState());
    }

    @Test void differentObjectivesUseTheirOwnVisibleGadgetAndHiddenMenu() {
        for (var row : new int[][] {
                {4016206,70293185,7}, {4016306,70293370,1117}, {4016310,70293191,324},
                {4016312,70293269,1346}, {4016408,70293233,7}, {7906704,70293180,7}}) {
            var quest = activate(row[0]);
            var guide = quest.getQuestData().getGuide();
            host.getPosition().set(QuestPoint48.parse(100, guide.getParam().get(0)).pos());
            var top = operator();
            assertNotNull(top);
            assertEquals(70950037,top.getGadgetId());
            assertEquals(List.of(row[2]),top.toProto().getGadget().getWorktop().getOptionListList());
            assertEquals(row[0] == 4016310 ? 5 : 1, gadgets(row[1]).size());
            assertTrue(gadgets(row[1]).stream().anyMatch(g ->
                    top.getPosition().computeDistance(g.getPosition()) < 0.001));
            assertTrue(gadgets(70293164).isEmpty());
            quest.setState(QUEST_STATE_FINISHED);
            scene.onTick();
            assertTrue(gadgets(row[1]).isEmpty());
        }
    }

    @Test void firstLighthouseTalkDoesNotFailOnItsOwnPredecessor() throws Exception {
        var entry = activate(7906001);
        FairyTalesQuest48.notifyLua(entry,"7906001");
        drain();
        assertEquals(QUEST_STATE_UNFINISHED, manager.getQuestById(7906002).getState());
        host.getPosition().set(1004,204,742);
        assertNotNull(scene.getFairyTalesQuests().resolveNpc(host,79060,7906002,21448));
        host.getTalkManager().saveTalkToQuest(7906001,79060);
        manager.queueEvent(QuestContent.QUEST_CONTENT_COMPLETE_TALK,7906001);
        drain();
        assertEquals(QUEST_STATE_UNFINISHED, manager.getQuestById(7906025).getState());
    }

    @Test void retryMonitorEndsOnlyAfterTheActualEscape() throws Exception {
        manager.addQuest(7906402);
        drain();
        var monitor = manager.getQuestById(7906407);
        assertEquals(QUEST_STATE_UNFINISHED, monitor.getState());
        var escape = activate(7906221);
        escape.setState(QUEST_STATE_FINISHED);
        escape.triggerStateEvents();
        drain();
        assertEquals(QUEST_STATE_FINISHED, monitor.getState());
        assertFalse(monitor.getMainQuest().isActive());
    }

    @Test void bothOfferingsAreRequired() throws Exception {
        var objective = manager.addQuest(7906015);
        drain();
        manager.queueEvent(QuestContent.QUEST_CONTENT_FINISH_ITEM_GIVING,7906001,0);
        drain();
        assertEquals(QUEST_STATE_FINISHED,manager.getQuestById(7906014).getState());
        assertEquals(QUEST_STATE_UNFINISHED,objective.getState());
        assertEquals(QUEST_STATE_UNFINISHED,manager.getQuestById(7906019).getState());
        manager.queueEvent(QuestContent.QUEST_CONTENT_FINISH_ITEM_GIVING,7906002,0);
        drain();
        assertEquals(QUEST_STATE_FINISHED,objective.getState());
        assertEquals(QUEST_STATE_UNFINISHED,manager.getQuestById(7906016).getState());
    }

    @Test void secondTrainingIgnoresEarlierConversation() throws Exception {
        var talk = activate(7906510);
        host.getTalkManager().saveTalkToQuest(7906514,79065);
        host.getTalkManager().saveTalkToQuest(7906515,79065);
        manager.queueEvent(QuestContent.QUEST_CONTENT_COMPLETE_TALK,7906515);
        drain();
        assertEquals(QUEST_STATE_FINISHED,talk.getState());
        assertEquals(QUEST_STATE_UNFINISHED,manager.getQuestById(7906511).getState());
    }

    @Test void existingGroupsAndDepartureTakePrecedence() throws Exception {
        activate(4016303);
        host.getPosition().set(35,390,-337);
        var train = station(105050);
        assertNotNull(train);
        assertEquals(610001105, train.getGroupId());
        assertEquals(105050, train.getConfigId());
        groups.put(610001105, allocate(SceneGroupInstance.class));
        assertFalse(train.select(host, 77));
        assertNull(operator());
        groups.clear();
        assertNotNull(operator());
        host.setSceneLoadState(Player.SceneLoadState.NONE);
        assertNull(operator());
        assertEquals(List.of(avatar), List.copyOf(scene.getEntities().values()));
    }

    @Test void starPathRequiresFiveSeparatePosts() throws Exception {
        var q = activate(4016310);
        host.getPosition().set(361,538,204);
        var visited = new HashSet<String>();
        for (int i=0;i<5;i++) {
            var top=operator();
            assertTrue(visited.add(top.getPosition().toString()));
            assertEquals(5, gadgets(70293191).size());
            assertEquals(i, gadgets(70293191).stream().filter(g -> g.getState() == 201).count());
            assertNotNull(top);
            host.getPosition().set(top.getPosition());
            assertEquals(QUEST_STATE_UNFINISHED,q.getState());
            assertTrue(top.select(host,324));
            assertFalse(top.select(host,324));
            drain();
        }
        assertEquals(QUEST_STATE_FINISHED,q.getState());
        assertEquals(QUEST_STATE_UNFINISHED,manager.getQuestById(4016311).getState());
    }

    @Test void inventoryRowsAndOldSavesRetainTheirCondition() throws Exception {
        for (int id=4016230;id<=4016232;id++) {
            var q = activate(id);
            var c = q.getQuestData().getFinishCond().get(0);
            assertEquals(QuestContent.QUEST_CONTENT_OBTAIN_ITEM,c.getType());
            assertEquals(id - 4016230 + 121007,c.getParam()[0]);
            set(q, GameQuest.class, "finishProgressList", new int[0]);
            q.setConfig(q.getQuestData());
            assertEquals(1,q.getFinishProgressList().length);
        }
    }

    @Test void evaluateSatisfiedForestBranchesAndRecoverLostPredecessors() throws Exception {
        for (int id : new int[] {4016219,4016221,4016220}) {
            manager.getQuestById(id).setState(QUEST_STATE_FINISHED);
        }
        var q = activate(4016227);
        manager.checkQuestAlreadyFulfilled(q);
        drain();
        assertEquals(QUEST_STATE_UNFINISHED,manager.getQuestById(4016215).getState());
        assertEquals(4016219,manager.getQuestById(4016210).getQuestData().getAcceptCond().get(0).getParam()[0]);
        assertEquals(4016234,manager.getQuestById(4016238).getQuestData().getAcceptCond().get(0).getParam()[0]);
    }

    @Test void dungeonRequiresActualSceneLoad() throws Exception {
        var q = activate(4016415);
        FairyTalesQuest48.entered(host);
        drain();
        assertEquals(QUEST_STATE_UNFINISHED, q.getState());
        host.setSceneId(20220);
        FairyTalesQuest48.entered(host);
        drain();
        assertEquals(QUEST_STATE_FINISHED, q.getState());
        assertEquals(QUEST_STATE_UNFINISHED,manager.getQuestById(4016416).getState());
    }

    @Test void checkEveryExportedLuaObjective() throws Exception {
        var resolve = FairyTalesQuestRules48.class.getDeclaredMethod("resolve",
                QuestData.class, int.class, Position.class);
        resolve.setAccessible(true);
        var missing = new ArrayList<Integer>();
        var missingGadgets = new ArrayList<Integer>();
        var ids = new TreeSet<Integer>();
        int story = 0, world = 0;
        for (var parent : manager.getActiveMainQuests()) {
            for (var quest : parent.getChildQuests().values()) {
                var row = quest.getQuestData();
                if (row.getFinishCond().stream().noneMatch(c ->
                        c.getType() == QuestContent.QUEST_CONTENT_LUA_NOTIFY)) continue;
                boolean located = false;
                for (int id : new int[] {100,20220,20221,20223}) {
                    var target = resolve.invoke(null,row,id,new Position());
                    if (target != null) {
                        var accessor = target.getClass().getDeclaredMethod("rule");
                        accessor.setAccessible(true);
                        var rule = accessor.invoke(target);
                        var actions = rule.getClass().getDeclaredField("actions");
                        actions.setAccessible(true);
                        var sequence = (List<?>) actions.get(rule);
                        boolean hasModel = !sequence.isEmpty();
                        for (var step : sequence) {
                            for (var fieldName : List.of("model", "device")) {
                                var field = step.getClass().getDeclaredField(fieldName);
                                field.setAccessible(true);
                                int gadget = field.getInt(step);
                                if (fieldName.equals("device") && gadget == 0) continue;
                                var config = GameData.getGadgetDataMap().get(gadget);
                                assertNotNull(config, "Missing stage model " + gadget + " at " + row.getId());
                                assertFalse(config.getJsonName().isBlank());
                                assertNotEquals(70293164, gadget);
                                ids.add(gadget);
                            }
                        }
                        for (var name : List.of("model","operator","movingModel","rearModel","device")) {
                            var field = rule.getClass().getDeclaredField(name);
                            field.setAccessible(true);
                            int gadget = field.getInt(rule);
                            if (gadget == 0) continue;
                            var config = GameData.getGadgetDataMap().get(gadget);
                            assertNotNull(config, "Missing gadget " + gadget + " at " + row.getId());
                            assertFalse(config.getJsonName().isBlank());
                            assertNotEquals(70293164,gadget);
                            if (name.equals("operator")) {
                                assertEquals(emu.grasscutter.game.props.EntityType.Worktop,config.getType());
                                assertTrue(config.isInteractive());
                            }
                            ids.add(gadget);
                            hasModel = true;
                        }
                        if (!hasModel) missingGadgets.add(row.getId());
                        located = true;
                        break;
                    }
                }
                if (!located) missing.add(row.getId());
                else if (row.getMainId() < 79060) story++;
                else world++;
            }
        }
        assertTrue(missing.isEmpty(), missing::toString);
        assertTrue(missingGadgets.isEmpty(),missingGadgets::toString);
        System.out.println("Configured gadgets=" + ids);
        assertEquals(29,story);
        assertTrue(world >= 70);
        System.out.println("Resolved Lua targets story=" + story + ", world=" + world);
    }

    @Test void pickEachMaterialOnceAndReachTheReturnDialogue() throws Exception {
        var bag = new Inventory(host) {
            final Set<Integer> collected = new HashSet<>();
            @Override public int getItemCountById(int id) { return collected.contains(id) ? 1 : 0; }
            @Override public boolean addItem(GameItem item, ActionReason reason) {
                assertTrue(collected.add(item.getItemId()));
                manager.queueEvent(QuestContent.QUEST_CONTENT_OBTAIN_ITEM, item.getItemId(), 1);
                return true;
            }
        };
        set(host, Player.class, "inventory", bag);
        host.getPosition().set(-139.625f,485.5f,-826.876f);
        activate(4016230);
        for (int i=0; i<3; i++) {
            scene.onTick();
            var item = (EntityItem) scene.getEntities().values().stream()
                    .filter(EntityItem.class::isInstance).findFirst().orElseThrow();
            assertEquals(70711631+i,item.getGadgetId());
            var request = GadgetInteractReq.newBuilder().setGadgetEntityId(item.getId())
                    .setGadgetId(item.getGadgetId()).build();
            item.onInteract(host,request);
            drain();
            item.onInteract(host,request);
            assertEquals(i+1,bag.collected.size());
            assertEquals(QUEST_STATE_FINISHED, manager.getQuestById(4016230+i).getState());
        }
        assertEquals(QUEST_STATE_UNFINISHED, manager.getQuestById(4016217).getState());
    }

    @Test void dialogueAndMonitorsCanRunTogether() throws Exception {
        var monitor = activate(7906273);
        var prev = activate(7906229);
        prev.setState(QUEST_STATE_FINISHED);
        prev.triggerStateEvents();
        drain();
        assertEquals(QUEST_STATE_UNFINISHED, manager.getQuestById(7906230).getState());
        assertEquals(QUEST_STATE_UNFINISHED, monitor.getState());
        assertEquals(7906260, manager.getQuestById(7906272).getQuestData().getAcceptCond().get(0).getParam()[0]);
        assertEquals(7906002, manager.getQuestById(7906025).getQuestData().getAcceptCond().get(0).getParam()[0]);
    }

    @Test void sideQuestAndRewindHaveNpcData() {
        activate(4016316);
        host.getPosition().set(363,538,205);
        assertNotNull(scene.getFairyTalesQuests().resolveNpc(host,40163,4016316,1075));
        activate(7906501);
        var point = QuestPoint48.parse(100,"DUMMY_POS 910003001");
        assertEquals(-219.492f, point.pos().getX(), 0.001f);
        assertEquals(44.792f, point.rot().getY(), 0.001f);
        assertNull(QuestPoint48.parse(3,"DUMMY_POS 910003001"));
        host.getPosition().set(point.pos());
        assertNotNull(scene.getFairyTalesQuests().resolveNpc(host,79065,7906501,21467));
    }
}
