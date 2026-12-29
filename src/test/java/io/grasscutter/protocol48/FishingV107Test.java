package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.config.Configuration;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.config.ConfigGlobalCombat;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.data.excels.monster.MonsterData;
import emu.grasscutter.data.excels.scene.SceneData;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.entity.gadget.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.*;
import emu.grasscutter.game.quest.QuestManager;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.scripts.*;
import emu.grasscutter.scripts.data.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.PacketOpenStateUpdateNotify;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Future;
import org.junit.jupiter.api.*;

class FishingV107Test {
    static Descriptors.FileDescriptor schema;
    static final Map<Integer, GadgetData> pools = new HashMap<>();
    static final Map<Integer, MonsterData> fish = new HashMap<>();
    final WidgetPlacementV71Test env = new WidgetPlacementV71Test();
    Map<Integer, MonsterData> saved;
    ConfigGlobalCombat oldCombat;
    Lake scene;
    ClockWorld world;
    Scripts scripts;

    public static class ClockWorld extends WidgetPlacementV71Test.TestWorld {
        int hour;

        @Override
        public int getGameTimeHours() {
            return hour;
        }

        @Override
        public int getNextEntityId(EntityIdType type) {
            return (type.getId() << 24) | ++next;
        }
    }

    public static class Lake extends WidgetPlacementV71Test.TestScene {
        @Override
        public void broadcastPacket(BasePacket packet) {
            player.packets.add(packet);
        }

        @Override
        public void addEntity(GameEntity e) {
            addEntities(List.of(e));
        }

        @Override
        public void removeEntity(GameEntity e, VisionType type) {
            removeEntities(List.of(e), type);
        }
    }

    public static class Scripts extends SceneScriptManager {
        Scripts() {
            super(null);
        }

        // Keep the production grid, suite and visibility paths. Never persist test groups.
        SceneGroupInstance instance;

        @Override
        public void loadGroupFromScript(SceneGroup group) {
            group.load(getScene().getId());
            instance = new SceneGroupInstance(group, getScene().getHost());
        }

        @Override
        public SceneGroupInstance getGroupInstanceById(int id) {
            return instance != null && instance.getGroupId() == id ? instance : null;
        }

        @Override
        public void unregisterGroup(SceneGroup group) {
            instance = null;
        }

        @Override
        public SceneGroupInstance getCachedGroupInstanceById(int id) {
            return null;
        }

        @Override
        public Future<?> callEvent(ScriptArgs args) {
            return null;
        }
    }

    private static JsonArray rows(String name) throws Exception {
        return JsonParser.parseString(
                        Files.readString(Path.of("resources/ExcelBinOutput/" + name + "ExcelConfigData.json")))
                .getAsJsonArray();
    }

    @BeforeAll
    static void load() throws Exception {
        try (var in = FishingV107Test.class.getResourceAsStream("/protocol48/all-native-v78.pb")) {
            schema =
                    Descriptors.FileDescriptor.buildFrom(
                            DescriptorProtos.FileDescriptorSet.parseFrom(in).getFile(0),
                            new Descriptors.FileDescriptor[0]);
        }
        if (ScriptLoader.getEngine() == null) ScriptLoader.init();
        var gson = new Gson();
        for (var row : rows("Gadget")) {
            if (!row.getAsJsonObject().has("type")
                    || !"FishPool".equals(row.getAsJsonObject().get("type").getAsString())) continue;
            var data = gson.fromJson(row, GadgetData.class);
            pools.put(data.getId(), data);
        }
        for (var row : rows("Monster")) {
            if (!row.getAsJsonObject().has("type")
                    || !"MONSTER_FISH".equals(row.getAsJsonObject().get("type").getAsString())) continue;
            var data = gson.fromJson(row, MonsterData.class);
            fish.put(data.getId(), data);
        }
    }

    @BeforeEach
    void setup() throws Exception {
        env.setup();
        saved = new HashMap<>(GameData.getMonsterDataMap());
        oldCombat = GameData.getConfigGlobalCombat();
        GameData.getGadgetDataMap().putAll(pools);
        GameData.getMonsterDataMap().putAll(fish);
        var combat = new ConfigGlobalCombat();
        var abilities = combat.new DefaultAbilities();
        abilities.setNonHumanoidMoveAbilities(List.of());
        combat.setDefaultAbilities(abilities);
        GameData.setConfigGlobalCombat(combat);
        world = allocate(ClockWorld.class);
        world.player = env.player;
        world.hour = 6;
        env.player.world = world;
        scene = allocate(Lake.class);
        scene.player = env.player;
        env.player.scene = scene;
        scene.entities = new HashMap<>();
        set(scene, Scene.class, "entities", scene.entities);
        set(scene, Scene.class, "players", List.of(env.player));
        set(scene, Scene.class, "loadedGroups", new HashSet<SceneGroup>());
        set(scene, Scene.class, "sceneData", new SceneData());
        scripts = allocate(Scripts.class);
        set(scripts, SceneScriptManager.class, "scene", scene);
        set(scene, Scene.class, "scriptManager", scripts);
        set(env.player, Player.class, "openStates", new HashMap<>(Map.of(1410, 1)));
        env.router.registerPacketHandler(HandlerEnterFishingReq.class);
        env.router.registerPacketHandler(HandlerStartFishingReq.class);
        env.router.registerPacketHandler(HandlerExitFishingReq.class);
    }

    @AfterEach
    void restore() {
        env.cleanup();
        GameData.getMonsterDataMap().clear();
        GameData.getMonsterDataMap().putAll(saved);
        GameData.setConfigGlobalCombat(oldCombat);
    }

    private EntityGadget spawn(int sceneId, int groupId, int configId) {
        var group = SceneGroup.of(groupId).load(sceneId);
        assertNotNull(group.gadgets, "Lua group " + groupId);
        var meta = group.gadgets.get(configId);
        assertNotNull(meta, "Lua gadget " + configId);
        assertTrue(
                group.suites.stream().anyMatch(s -> s.sceneGadgets.contains(meta)),
                "Missing from suites: " + configId);
        var entity = scripts.createGadget(groupId, groupId / 1000 % 10000, meta);
        assertInstanceOf(GadgetFishPool.class, entity.getContent());
        env.player.position.set(entity.getPosition());
        scene.addEntity(entity);
        return entity;
    }

    private Message decode(String raw, int id, BasePacket packet) throws Exception {
        var wire = Protocol48.outbound(packet);
        assertNotNull(wire);
        assertEquals(id, wire.getOpcode());
        var msg = DynamicMessage.parseFrom(schema.findMessageTypeByName(raw), wire.getData());
        assertTrue(msg.getUnknownFields().asMap().isEmpty());
        return msg;
    }

    private List<?> appeared(int i) throws Exception {
        return (List<?>) field(decode("LHNIPONJCPF", 21014, env.player.packets.get(i)), 8);
    }

    @Test
    void actualLuaAndWireKeepBothFishingAreasAndEveryFishOwner() throws Exception {
        var pool = spawn(3, 133223371, 371001);
        var gadget = (Message) field((Message) appeared(0).get(0), 13);
        assertEquals(true, field(gadget, 10));
        var info = (Message) field(gadget, 59);
        assertEquals(3010, field(info, 1));
        assertEquals(List.of(300054, 300055), field(info, 2));
        pool.onTick(1);
        var children = appeared(1);
        assertEquals(pool.getChildren().size(), children.size());
        assertTrue(children.size() >= 4);
        var positions = new HashSet<>();
        for (var child : children) {
            var entity = (Message) child;
            var monster = (Message) field(entity, 11);
            var fishInfo = (Message) field(monster, 50);
            assertTrue(fish.containsKey((Integer) field(monster, 1)));
            assertTrue((Integer) field(fishInfo, 1) > 0);
            assertEquals(pool.getId(), field(fishInfo, 2));
            assertEquals(pool.getGadgetId(), field(fishInfo, 4));
            assertEquals(pool.getPosition().getX(), field((Message) field(fishInfo, 3), 1));
            assertTrue(positions.add(field((Message) field(entity, 4), 1)));
        }
        pool.onTick(2);
        assertEquals(2, env.player.packets.size());
        assertEquals(children.size() + 1, scene.entities.size());
        var previous = List.copyOf(pool.getChildren());
        world.hour = 18;
        pool.onTick(3);
        assertTrue(previous.stream().noneMatch(scene::isInScene));
        assertEquals(1 + children.size(), scene.entities.size());
        scene.removeEntity(pool, VisionType.VISION_TYPE_REMOVE);
        assertTrue(scene.entities.isEmpty());
        assertTrue(pool.getChildren().isEmpty());
        pool.onTick(4);
        assertTrue(scene.entities.isEmpty());
    }

    @Test
    void allPermanentPoolsAreReachableAndStockedDayAndNight() {
        var found = new TreeSet<Integer>();
        boolean old = Configuration.GAME_OPTIONS.questing.enabled;
        Configuration.GAME_OPTIONS.questing.enabled = false;
        try {
            var metas = new HashMap<Integer, SceneMeta>();
            for (int id :
                    new int[] {
                        133001055, 133002042, 133002044, 133002054, 133003052, 133003056, 133007071, 133007072,
                        133101015, 133102168, 133102169, 133102170, 133103129, 133103153, 133103223, 133104282,
                        133104450, 133104451, 133108192, 133209063, 133210486, 133211019, 133212581, 133213548,
                        133213550, 133217233, 133222265, 133223270, 133223371, 133301395, 133303151, 133304204,
                        133304205, 133304279, 133307097, 133310512, 133314078, 133315125, 133315126, 133315130,
                        133401305, 133401404, 133402081, 133403303, 133403305, 133404652, 133404654, 133404655,
                        133405102, 133408728, 133409375, 155007112, 155008151, 155008152, 166001122, 166001207
                    }) {
                int sceneId = id / 10000000 % 10;
                var meta = metas.computeIfAbsent(sceneId, SceneMeta::of);
                var block = meta.blocks.get(id / 1000 % 10000);
                assertNotNull(block, "missing block for " + id);
                block.load(sceneId, meta.context);
                var group = block.groups.get(id);
                assertNotNull(group, "unlinked fishing group " + id);
                assertFalse(group.dynamic_load, "dynamic group " + id);
                group.load(sceneId);
                var suite = group.getSuiteByIndex(group.findInitSuiteIndex(0));
                assertNotNull(suite, "no initial suite " + id);
                var active =
                        suite.sceneGadgets.stream().filter(g -> pools.containsKey(g.gadget_id)).toList();
                assertFalse(active.isEmpty(), "empty initial suite " + id);
                for (var g : active) {
                    var pool = scripts.createGadget(group.id, block.id, g);
                    scene.addEntity(pool);
                    checkStock(found, pool);
                    scene.removeEntity(pool, VisionType.VISION_TYPE_REMOVE);
                    assertTrue(scene.entities.isEmpty());
                }
            }
            assertEquals(57, found.size());
            var extra = new HashMap<Integer, EntityGadget>();
            for (var point :
                    List.of(
                            new Position(1894, 280, 1724),
                            new Position(909, 256, 2305),
                            new Position(1868, 200, 1106),
                            new Position(117, 202, 6141),
                            new Position(3541, 440, 3915),
                            new Position(2651, 440, 4340),
                            new Position(3234, 442, 4467),
                            new Position(2959, 440, 3822))) {
                env.player.position.set(point);
                FishingData48.updateSupplemental(scene, extra);
                assertEquals(1, extra.size());
                checkStock(found, extra.values().iterator().next());
            }
            assertEquals(65, found.size());
        } finally {
            Configuration.GAME_OPTIONS.questing.enabled = old;
        }
    }

    private void checkStock(Set<Integer> found, EntityGadget pool) {
        var info = pool.toProto().getGadget();
        assertTrue(info.getIsEnableInteract());
        assertTrue(info.getFishPoolInfo().getFishAreaListCount() > 0);
        assertTrue(
                found.add(info.getFishPoolInfo().getPoolId()),
                "duplicate pool " + info.getFishPoolInfo().getPoolId());
        for (int hour : new int[] {12, 22}) {
            world.hour = hour;
            pool.onTick(1);
            assertTrue(pool.getChildren().size() >= 4);
            for (var child : pool.getChildren()) {
                assertTrue(fish.containsKey(child.getEntityTypeId()));
                assertEquals(
                        pool.getId(), child.toProto().getMonster().getFishInfo().getFishPoolEntityId());
            }
        }
    }

    @Test
    void realLuaStocksWorkAcrossRegionsAndSubscenes() {
        for (var ids :
                new int[][] {
                    {3, 133003052, 52001, 1001},
                    {3, 133102169, 169001, 2007},
                    {3, 133303151, 151001, 4007},
                    {3, 133303151, 151002, 4008},
                    {3, 133314078, 78001, 4012},
                    {3, 133401305, 305001, 5007},
                    {3, 133405102, 102001, 5015},
                    {5, 155008151, 151001, 3011},
                    {6, 166001122, 122001, 2012}
                }) {
            var pool = spawn(ids[0], ids[1], ids[2]);
            assertEquals(ids[3], pool.toProto().getGadget().getFishPoolInfo().getPoolId());
            for (int hour : new int[] {6, 18}) {
                world.hour = hour;
                pool.onTick(1);
                assertFalse(pool.getChildren().isEmpty());
                for (var child : pool.getChildren()) {
                    assertTrue(child.isAlive());
                    assertTrue(child.getPosition().computeDistance(pool.getPosition()) < 2.2);
                    assertEquals(pool.getPosition().getY(), child.getPosition().getY());
                }
            }
            scene.removeEntity(pool, VisionType.VISION_TYPE_REMOVE);
            assertTrue(scene.entities.isEmpty());
        }
    }

    @Test
    void supplementalPoolsFollowDistanceAndNeverDuplicate() {
        var map = new HashMap<Integer, EntityGadget>();
        env.player.position.set(1894, 280, 1724);
        FishingData48.updateSupplemental(scene, map);
        assertEquals(1, map.size());
        var pool = map.get(2014);
        pool.onTick(1);
        assertEquals(
                List.of(300094), pool.toProto().getGadget().getFishPoolInfo().getFishAreaListList());
        FishingData48.updateSupplemental(scene, map);
        assertSame(pool, map.get(2014));
        assertEquals(pool.getChildren().size() + 1, scene.entities.size());
        env.player.position.set(0, 0, 0);
        FishingData48.updateSupplemental(scene, map);
        assertTrue(map.isEmpty());
        assertTrue(scene.entities.isEmpty());
    }

    @Test
    void missingBlockLinksPreserveExistingGroups() {
        var block = new SceneBlock();
        block.sceneId = 3;
        block.id = 3401;
        block.groups = new HashMap<>();
        var existing = SceneGroup.of(133401404);
        block.groups.put(existing.id, existing);
        FishingData48.linkGroups(block);
        assertSame(existing, block.groups.get(existing.id));
        assertEquals(3401, block.groups.get(133401305).block_id);
        assertEquals(2, block.groups.size());
    }

    private Message request(int opcode, String name, int reply, String raw, int... fields)
            throws Exception {
        var msg = DynamicMessage.newBuilder(schema.findMessageTypeByName(name));
        for (int i = 0; i < fields.length; i += 2)
            msg.setField(msg.getDescriptorForType().findFieldByNumber(fields[i]), fields[i + 1]);
        env.player.packets.clear();
        env.router.handle(env.session, opcode, new byte[0], msg.build().toByteArray());
        assertEquals(1, env.player.packets.size());
        return decode(raw, reply, env.player.packets.get(0));
    }

    @Test
    void enterStartExitUse4_8PacketsAndRejectUnavailablePools() throws Exception {
        var pool = spawn(3, 133003052, 52001);
        int id = pool.getId();
        var entered = request(28283, "OGIMKMOEEPE", 2652, "KHOADHAOJGN", 9, id);
        assertEquals(id, field(entered, 8));
        assertEquals(0, field(entered, 6));
        var started = request(8846, "JLMEEBPOPAM", 3344, "IJFCLLFGLFL", 8, id, 6, 0x04000007);
        assertEquals(id, field(started, 12));
        assertEquals(0, field(started, 13));
        assertEquals(0, field(request(218, "NMJHJDBMDDK", 28937, "LLMAEDFGECB"), 11));
        env.player.getOpenStates().put(1410, 0);
        assertEquals(11002, field(request(28283, "OGIMKMOEEPE", 2652, "KHOADHAOJGN", 9, id), 6));
        env.player.getOpenStates().put(1410, 1);
        env.player.position.set(0, 0, 0);
        assertEquals(11002, field(request(28283, "OGIMKMOEEPE", 2652, "KHOADHAOJGN", 9, id), 6));
    }

    @Test
    void loginSendsFishingUnlockOnlyWhenQuestingIsDisabledWithoutPrerequisite() throws Exception {
        var savedStates = new ArrayList<>(GameData.getOpenStateList());
        var old = Configuration.GAME_OPTIONS.questing.enabled;
        try {
            var player = env.player;
            var progress = new PlayerProgressManager(player);
            set(player, Player.class, "progressManager", progress);
            set(player, Player.class, "questManager", new QuestManager(player));
            GameData.getOpenStateList().clear();
            for (var state :
                    new Gson()
                            .fromJson(
                                    Files.readString(Path.of("resources/ExcelBinOutput/OpenStateConfigData.json")),
                                    OpenStateData[].class)) {
                if (state.getId() == 1410) state.onLoad();
            }
            assertEquals(1, GameData.getOpenStateList().size());
            player.getOpenStates().put(1410, 0);
            for (boolean enabled : new boolean[] {true, false}) {
                Configuration.GAME_OPTIONS.questing.enabled = enabled;
                progress.tryUnlockOpenStates(false);
                var packet = decode("DFLJNLJIFEM", 7645, new PacketOpenStateUpdateNotify(player));
                var entries = (List<?>) field(packet, 11);
                assertEquals(1, entries.size());
                var entry = (Message) entries.get(0);
                assertEquals(1410, field(entry, 1));
                assertEquals(enabled ? 0 : 1, field(entry, 2));
            }
        } finally {
            GameData.getOpenStateList().clear();
            GameData.getOpenStateList().addAll(savedStates);
            Configuration.GAME_OPTIONS.questing.enabled = old;
        }
    }

    @Test
    void restoredFontaineGroupLoadsInteractsAndUnloadsByPlayerDistance() throws Exception {
        var meta = SceneMeta.of(3);
        var block = meta.blocks.get(3401).load(3, meta.context);
        var group = block.groups.get(133401305);
        assertNotNull(group);
        // Limit grid generation to this actual Lua group and keep it out of the disk cache.
        meta.blocks = Map.of(block.id, block);
        block.groups = Map.of(group.id, group);
        set(scripts, SceneScriptManager.class, "meta", meta);
        set(scripts, SceneScriptManager.class, "currentTriggers", new HashMap<>());
        set(scripts, SceneScriptManager.class, "loadedGroupSetPerBlock", new HashMap<>());
        set(scripts, SceneScriptManager.class, "noCacheGroupGridsToDisk", true);
        set(scene, Scene.class, "loadedBlocks", new HashSet<SceneBlock>());
        set(env.player, Player.class, "playerProgress", new PlayerProgress());
        set(env.player, Player.class, "questManager", new QuestManager(env.player));
        env.router.registerPacketHandler(HandlerGadgetInteractReq.class);

        var gridField = SceneScriptManager.class.getDeclaredField("groupGridsCache");
        gridField.setAccessible(true);
        @SuppressWarnings("unchecked")
        var grids = (Map<Integer, ?>) gridField.get(null);
        checkGridAndRestore(grids, group);
    }

    private <T> void checkGridAndRestore(Map<Integer, T> grids, SceneGroup group) throws Exception {
        var previous = grids.remove(3);
        try {
            env.player.position.set(3752, 440, 4262);
            scene.checkGroups();
            assertTrue(scene.getLoadedGroups().contains(group));
            var pool = assertInstanceOf(EntityGadget.class, scene.getEntityByConfigId(305001, group.id));
            var gadget = (Message) field((Message) appeared(0).get(0), 13);
            assertEquals(true, field(gadget, 10));
            assertEquals(5007, field((Message) field(gadget, 59), 1));
            pool.onTick(1);
            assertTrue(pool.getChildren().size() >= 4);
            var response =
                    request(
                            1214, "OBPCEKINCLP", 20442, "NFLDDMGJNPB", 7, pool.getGadgetId(), 8, pool.getId());
            assertEquals(0, field(response, 10));
            assertEquals(pool.getId(), field(response, 3));
            assertEquals(15, ((Descriptors.EnumValueDescriptor) field(response, 2)).getNumber());
            assertTrue(scene.isInScene(pool));
            env.player.position.set(0, 0, 0);
            scene.checkGroups();
            assertTrue(scene.entities.isEmpty());
            assertTrue(scene.getLoadedGroups().isEmpty());
            env.player.position.set(3752, 440, 4262);
            scene.checkGroups();
            assertEquals(1, scene.entities.size());
            assertNotSame(pool, scene.getEntityByConfigId(305001, group.id));
        } finally {
            grids.remove(3);
            if (previous != null) grids.put(3, previous);
        }
    }
}
