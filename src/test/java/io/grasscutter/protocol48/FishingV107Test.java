package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.config.Configuration;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.GameDepot;
import emu.grasscutter.data.ResourceLoader.AvatarConfig;
import emu.grasscutter.data.binout.AbilityEmbryoEntry;
import emu.grasscutter.data.binout.config.ConfigGlobalCombat;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.data.excels.avatar.*;
import emu.grasscutter.data.excels.monster.MonsterData;
import emu.grasscutter.data.excels.scene.SceneData;
import emu.grasscutter.game.avatar.*;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.entity.gadget.*;
import emu.grasscutter.game.inventory.*;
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
import emu.grasscutter.server.packet.send.PacketSceneTeamUpdateNotify;
import emu.grasscutter.utils.JsonUtils;
import emu.grasscutter.utils.Utils;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Future;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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
        env.router.registerPacketHandler(HandlerFishCastRodReq.class);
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

    private void party(int traveler, int... members) throws Exception {
        var p = env.player;
        p.setMainCharacterId(traveler);
        set(p, Player.class, "avatars", new AvatarStorage(p));
        set(world, World.class, "players", List.of(p));
        set(scene, Scene.class, "weaponEntities", new HashMap<Integer, GameEntity>());
        p.team.getActiveTeam().clear();
        var ids = new LinkedHashSet<Integer>();
        for (int member : members) ids.add(member);
        ids.add(traveler);
        var gson = new Gson();
        for (int id : ids) {
            var avatar = new Avatar();
            set(avatar, Avatar.class, "owner", p);
            set(avatar, Avatar.class, "avatarId", id);
            set(avatar, Avatar.class, "guid", (1L << 32) + id);
            set(avatar, Avatar.class, "avatarData", new AvatarData());
            set(avatar, Avatar.class, "proudSkillList", Set.of());
            set(
                    avatar,
                    Avatar.class,
                    "skillDepot",
                    gson.fromJson("{\"skills\":[],\"talents\":[]}", AvatarSkillDepotData.class));
            avatar.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP, 100);
            var weapon =
                    new GameItem(
                            gson.fromJson(
                                    "{\"id\":11101,\"itemType\":\"ITEM_WEAPON\",\"equipType\":\"EQUIP_WEAPON\",\"gadgetId\":50011101}",
                                    ItemData.class));
            set(weapon, GameItem.class, "guid", (2L << 32) + id);
            avatar.getEquips().put(EquipType.EQUIP_WEAPON.getValue(), weapon);
            p.getAvatars().getAvatars().put(id, avatar);
        }
        for (int id : members) {
            var avatar = p.getAvatars().getAvatarById(id);
            p.team.getCurrentTeamInfo().addAvatar(avatar);
            p.team.getActiveTeam().add(new EntityAvatar(scene, avatar));
        }
        var current = p.team.getCurrentAvatarEntity();
        scene.entities.put(current.getId(), current);
    }

    private Message request(int opcode, String name, int reply, String raw, int... fields)
            throws Exception {
        dispatch(opcode, name, fields);
        assertEquals(1, env.player.packets.size());
        return decode(raw, reply, env.player.packets.get(0));
    }

    private void dispatch(int opcode, String name, int... fields) {
        var msg = DynamicMessage.newBuilder(schema.findMessageTypeByName(name));
        for (int i = 0; i < fields.length; i += 2)
            msg.setField(msg.getDescriptorForType().findFieldByNumber(fields[i]), fields[i + 1]);
        env.player.packets.clear();
        env.router.handle(env.session, opcode, new byte[0], msg.build().toByteArray());
    }

    private Message startFishing(int... fields) throws Exception {
        dispatch(8846, "JLMEEBPOPAM", fields);
        var team = env.player.team;
        assertEquals(3, env.player.packets.size());
        assertTrue(
                abilityHashes(0, team.getEntity().getId())
                        .contains(Utils.abilityHash("Avatar_Common_Fishing_OnTeam")));
        var avatar = abilityHashes(1, team.getCurrentAvatarEntity().getId());
        for (var name :
                List.of(
                        "Avatar_Common_Fishing",
                        "Avatar_Common_Fishing_Cast",
                        "Avatar_Common_Fishing_SelectBait",
                        "Avatar_Common_Fishing_RequestQuit"))
            assertEquals(1, Collections.frequency(avatar, Utils.abilityHash(name)), name);
        return decode("IJFCLLFGLFL", 3344, env.player.packets.get(2));
    }

    private void checkRemoval(int offset, EntityAvatar traveler) throws Exception {
        assertFalse(
                abilityHashes(offset, traveler.getId())
                        .contains(Utils.abilityHash("Avatar_Common_Fishing")));
        assertFalse(
                abilityHashes(offset + 1, env.player.team.getEntity().getId())
                        .contains(Utils.abilityHash("Avatar_Common_Fishing_OnTeam")));
    }

    private void exitFishing() throws Exception {
        var traveler = env.player.team.getCurrentAvatarEntity();
        dispatch(218, "NMJHJDBMDDK");
        assertEquals(0, field(decode("LLMAEDFGECB", 28937, env.player.packets.get(0)), 11));
        checkRemoval(1, traveler);
    }

    private Message cast(Position pos) throws Exception {
        return cast(pos, false);
    }

    private Message cast(Position pos, boolean endsVisit) throws Exception {
        var msg = DynamicMessage.newBuilder(schema.findMessageTypeByName("HFPGBNPBBCK"));
        var target = msg.getDescriptorForType().findFieldByNumber(3);
        var vector = DynamicMessage.newBuilder(target.getMessageType());
        vector.setField(target.getMessageType().findFieldByNumber(1), pos.getX());
        vector.setField(target.getMessageType().findFieldByNumber(2), pos.getY());
        vector.setField(target.getMessageType().findFieldByNumber(3), pos.getZ());
        msg.setField(target, vector.build());
        env.player.packets.clear();
        env.router.handle(env.session, 4569, new byte[0], msg.build().toByteArray());
        assertEquals(endsVisit ? 3 : 1, env.player.packets.size());
        if (endsVisit) checkRemoval(0, env.player.team.getCurrentAvatarEntity());
        return decode("CABKJMLJCPM", 4490, env.player.packets.get(endsVisit ? 2 : 0));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void travelerIsOnSceneBeforeTheDialogAndOriginalPartyReturns(boolean inParty) throws Exception {
        int main = inParty ? 10000005 : 10000007;
        party(main, 10000003, 10000021, inParty ? main : 10000006, 10000014);
        var p = env.player;
        var team = p.team;
        var savedParty = List.copyOf(team.getCurrentTeamInfo().getAvatars());
        team.getTeamResonances().add(10301);
        var original = List.copyOf(team.getActiveTeam());
        var previous = team.getCurrentAvatarEntity();
        var pool = spawn(3, 133003052, 52001);
        int id = pool.getId();
        set(p, Player.class, "playerProgress", new PlayerProgress());
        set(p, Player.class, "questManager", new QuestManager(p));
        env.router.registerPacketHandler(HandlerGadgetInteractReq.class);

        dispatch(1214, "OBPCEKINCLP", 7, pool.getGadgetId(), 8, id);
        var traveler = team.getCurrentAvatarEntity();
        assertSame(p.getAvatars().getAvatarById(main), traveler.getAvatar());
        assertFalse(scene.isInScene(previous));
        assertTrue(scene.isInScene(traveler));
        assertEquals(4, team.getActiveTeam().size());
        assertTrue(team.getTeamResonances().contains(10301));
        assertEquals(savedParty, team.getCurrentTeamInfo().getAvatars());
        int offset = inParty ? 0 : 1;
        assertEquals(4 + offset, p.packets.size());
        if (!inParty) {
            var teamNotify = decode("LDJGKFHNINH", 29164, p.packets.get(0));
            var actors = (List<?>) field(teamNotify, 8);
            assertEquals(4, actors.size());
            assertEquals(traveler.getId(), field((Message) actors.get(0), 3));
        }
        var appear = decode("LHNIPONJCPF", 21014, p.packets.get(1 + offset));
        assertEquals(3, ((Descriptors.EnumValueDescriptor) field(appear, 4)).getNumber());
        assertEquals(previous.getId(), field(appear, 12));
        var actor = (Message) ((List<?>) field(appear, 8)).get(0);
        assertEquals(main, field((Message) field(actor, 10), 2));
        var switched = decode("POACFOCHLFG", 8970, p.packets.get(2 + offset));
        assertEquals(traveler.getAvatar().getGuid(), field(switched, 14));
        var dialog = decode("NFLDDMGJNPB", 20442, p.packets.get(3 + offset));
        assertEquals(0, field(dialog, 10));
        assertEquals(id, field(dialog, 3));

        for (int i = 0; i < 2; i++) {
            assertEquals(0, field(request(28283, "OGIMKMOEEPE", 2652, "KHOADHAOJGN", 9, id), 6));
        }
        assertEquals(11001, field(cast(pool.getPosition()), 11));
        var started = startFishing(8, id);
        assertEquals(0, field(started, 13));
        assertEquals(id, field(started, 12));
        assertEquals(0, field(cast(pool.getPosition()), 11));
        assertEquals(11004, field(cast(new Position()), 11));
        exitFishing();
        assertSame(previous, team.getCurrentAvatarEntity());
        assertTrue(scene.isInScene(previous));
        assertFalse(scene.isInScene(traveler));
        assertEquals(original, team.getActiveTeam());
        assertTrue(team.getTeamResonances().contains(10301));
        assertEquals(savedParty, team.getCurrentTeamInfo().getAvatars());
        assertEquals(11001, field(cast(pool.getPosition()), 11));
        assertEquals(0, field(request(218, "NMJHJDBMDDK", 28937, "LLMAEDFGECB"), 11));
    }

    private List<Integer> abilityHashes(int packet, int entityId) throws Exception {
        var notify = decode("MBABEFKJIEM", 81, env.player.packets.get(packet));
        assertEquals(entityId, field(notify, 1));
        return abilityHashes((Message) field(notify, 7));
    }

    private List<Integer> abilityHashes(Message block) {
        var hashes = new ArrayList<Integer>();
        for (var value : (List<?>) field(block, 1)) {
            var embryo = (Message) value;
            assertTrue(embryo.getUnknownFields().asMap().isEmpty());
            assertEquals(hashes.size() + 1, field(embryo, 1));
            assertEquals(Utils.abilityHash("Default"), field(embryo, 3));
            hashes.add((Integer) field(embryo, 2));
        }
        return hashes;
    }

    @Test
    void correctedHydroAndOtherTravelerGroupsKeepTheirConfiguredAbilities() throws Exception {
        var groups =
                JsonUtils.loadToMap(
                        Path.of(
                                "resources/BinOutput/AbilityGroup/AbilityGroup_Other_PlayerElementAbility.json"),
                        String.class,
                        AvatarConfig.class);
        var depot = new AvatarSkillDepotData();
        for (var group : groups.entrySet()) {
            if (group.getKey().endsWith("_Water")) continue;
            var names = group.getValue().abilities.stream().map(Object::toString).toArray(String[]::new);
            depot.setAbilities(new AbilityEmbryoEntry(group.getKey(), names));
            assertEquals(
                    Arrays.stream(names).map(Utils::abilityHash).toList(),
                    depot.getAbilities(),
                    group.getKey());
        }
        var names =
                new String[] {"Avatar_PlayerBoy_Water_WeaponHide", "Avatar_PlayerBoy_ExtraAttack_Water"};
        depot.setAbilities(new AbilityEmbryoEntry("Avatar_Player_AbilityGroup_Boy_Water", names));
        assertEquals(Arrays.stream(names).map(Utils::abilityHash).toList(), depot.getAbilities());
    }

    private List<Integer> sceneAbilities(int index) throws Exception {
        var packet = new PacketSceneTeamUpdateNotify(env.player);
        var update = decode("LDJGKFHNINH", 29164, packet);
        var actor = (Message) ((List<?>) field(update, 8)).get(index);
        assertEquals(env.player.team.getActiveTeam().get(index).getId(), field(actor, 3));
        return abilityHashes((Message) field(actor, 15));
    }

    @ParameterizedTest
    @ValueSource(ints = {503, 703})
    void hydroTravelerUsesOnlyValidAbilitiesOnLoginAndAfterFishing(int depotId) throws Exception {
        int main = depotId == 503 ? 10000005 : 10000007;
        party(main, 10000093, 10000089, 10000096, main);
        var traveler = env.player.team.getActiveTeam().get(3).getAvatar();
        var previousGroups = GameDepot.getPlayerAbilities();
        var depots = GameData.getAvatarSkillDepotDataMap();
        var previousDepot = depots.get(depotId);
        try {
            GameDepot.setPlayerAbilities(
                    JsonUtils.loadToMap(
                            Path.of(
                                    "resources/BinOutput/AbilityGroup/AbilityGroup_Other_PlayerElementAbility.json"),
                            String.class,
                            AvatarConfig.class));
            var depot =
                    Arrays.stream(new Gson().fromJson(rows("AvatarSkillDepot"), AvatarSkillDepotData[].class))
                            .filter(d -> d.getId() == depotId)
                            .findFirst()
                            .orElseThrow();
            depot.onLoad();
            depots.put(depotId, depot);
            set(traveler, Avatar.class, "talentIdList", Set.of());
            set(traveler, Avatar.class, "skillDepotId", depotId);
            set(traveler, Avatar.class, "skillDepot", depot);

            var login = sceneAbilities(3);
            for (var invalid :
                    List.of(
                            "Avatar_Player_Water_ElementalBurst_CameraExit",
                            "Avatar_Player_Water_ElementalBurst_WeaponDisplay")) {
                assertFalse(login.contains(Utils.abilityHash(invalid)), "Missing 4.8 resource: " + invalid);
            }
            var expected =
                    List.of(
                            main == 10000005
                                    ? "Avatar_PlayerBoy_ExtraAttack_Water"
                                    : "Avatar_PlayerGirl_ExtraAttack_Water",
                            "Avatar_PlayerBoy_ElementalArt_Water",
                            "Avatar_Player_Water_ElementalBurst_Initiate",
                            "Avatar_PlayerBoy_Core_Heal",
                            "Avatar_PlayerBoy_Water_WeaponHide",
                            "Avatar_PlayerBoy_ElementalArt_Water_ElemBall");
            var definitions = new HashSet<String>();
            var file =
                    Path.of(
                            "resources/BinOutput/Ability/Temp/AvatarAbilities/ConfigAbility_Avatar_Player_Water.json");
            for (var row : JsonParser.parseString(Files.readString(file)).getAsJsonArray()) {
                var data = row.getAsJsonObject().getAsJsonObject("Default");
                if (data.has("isDynamicAbility") && data.get("isDynamicAbility").getAsBoolean())
                    definitions.add(data.get("abilityName").getAsString());
            }
            assertTrue(definitions.containsAll(expected));
            var expectedHashes = expected.stream().map(Utils::abilityHash).toList();
            assertEquals(expectedHashes, depot.getAbilities());
            assertTrue(login.containsAll(expectedHashes));
            assertFalse(login.contains(Utils.abilityHash("Avatar_Common_Fishing")));
            var pool = spawn(3, 133003052, 52001);
            dispatch(28283, "OGIMKMOEEPE", 9, pool.getId());
            assertEquals(0, field(startFishing(8, pool.getId()), 13));
            var during = sceneAbilities(3);
            assertTrue(during.containsAll(login));
            assertEquals(13, during.size() - login.size());
            exitFishing();
            assertEquals(login, sceneAbilities(3));
        } finally {
            GameDepot.setPlayerAbilities(previousGroups);
            if (previousDepot == null) depots.remove(depotId);
            else depots.put(depotId, previousDepot);
        }
    }

    @Test
    void startSuppliesFishingSkillsAndExitRestoresBothAbilityBlocks() throws Exception {
        party(10000007, 10000007, 10000003);
        var team = env.player.team;
        var traveler = team.getCurrentAvatarEntity();
        var other = team.getActiveTeam().get(1);
        var pool = spawn(3, 133003052, 52001);
        team.getTeamAbilityEmbryos().add("existingTeamAbility");
        var original = traveler.getAbilityControlBlock();
        var teamOriginal = team.getAbilityControlBlock();
        var teammateOriginal = other.getAbilityControlBlock();
        var expected = new ArrayList<Integer>();
        original.getAbilityEmbryoListList().forEach(e -> expected.add(e.getAbilityNameHash()));
        // The 4.8 fishing resource marks the avatar abilities dynamic. Rod, float and
        // projectile abilities belong to gadgets and must never be attached to the avatar.
        var config = Path.of("resources/BinOutput/Ability/Temp/ConfigAbility_Fishing.json");
        for (var entry : JsonParser.parseString(Files.readString(config)).getAsJsonArray()) {
            var data = entry.getAsJsonObject().getAsJsonObject("Default");
            if (data.has("isDynamicAbility") && data.get("isDynamicAbility").getAsBoolean())
                expected.add(Utils.abilityHash(data.get("abilityName").getAsString()));
        }
        assertEquals(original.getAbilityEmbryoListCount() + 13, expected.size());
        var expectedTeam = new ArrayList<Integer>();
        teamOriginal.getAbilityEmbryoListList().forEach(e -> expectedTeam.add(e.getAbilityNameHash()));
        expectedTeam.add(Utils.abilityHash("Avatar_Common_Fishing_OnTeam"));

        assertEquals(0, field(request(28283, "OGIMKMOEEPE", 2652, "KHOADHAOJGN", 9, pool.getId()), 6));
        assertEquals(original, traveler.getAbilityControlBlock());
        assertEquals(teamOriginal, team.getAbilityControlBlock());
        dispatch(8846, "JLMEEBPOPAM", 8, pool.getId());
        assertEquals(
                3, env.player.packets.size(), "Expected team and avatar updates plus StartFishingRsp");
        assertEquals(expectedTeam, abilityHashes(0, team.getEntity().getId()));
        assertEquals(expected, abilityHashes(1, traveler.getId()));
        assertEquals(0, field(decode("IJFCLLFGLFL", 3344, env.player.packets.get(2)), 13));
        assertEquals(teammateOriginal, other.getAbilityControlBlock());
        assertEquals(
                expected,
                traveler.getAbilityControlBlock().getAbilityEmbryoListList().stream()
                        .map(e -> e.getAbilityNameHash())
                        .toList());
        assertEquals(
                expectedTeam,
                team.getAbilityControlBlock().getAbilityEmbryoListList().stream()
                        .map(e -> e.getAbilityNameHash())
                        .toList());

        // Retrying start must not reapply the start trigger or reset casting.
        assertEquals(0, field(request(8846, "JLMEEBPOPAM", 3344, "IJFCLLFGLFL", 8, pool.getId()), 13));
        dispatch(218, "NMJHJDBMDDK");
        assertEquals(3, env.player.packets.size());
        assertEquals(0, field(decode("LLMAEDFGECB", 28937, env.player.packets.get(0)), 11));
        assertEquals(
                expected.subList(0, original.getAbilityEmbryoListCount()),
                abilityHashes(1, traveler.getId()));
        assertEquals(
                expectedTeam.subList(0, teamOriginal.getAbilityEmbryoListCount()),
                abilityHashes(2, team.getEntity().getId()));
        assertEquals(original, traveler.getAbilityControlBlock());
        assertEquals(teamOriginal, team.getAbilityControlBlock());
    }

    @Test
    void cancelDoesNotAttachSkillsAndWalkingAwayClearsThemOnEveryVisit() throws Exception {
        party(10000005, 10000005);
        var p = env.player;
        var traveler = p.team.getCurrentAvatarEntity();
        var pool = spawn(3, 133003052, 52001);
        var original = traveler.getAbilityControlBlock();
        var teamOriginal = p.team.getAbilityControlBlock();
        assertEquals(0, field(request(28283, "OGIMKMOEEPE", 2652, "KHOADHAOJGN", 9, pool.getId()), 6));
        assertEquals(0, field(request(218, "NMJHJDBMDDK", 28937, "LLMAEDFGECB"), 11));
        for (int i = 0; i < 2; i++) {
            p.position.set(pool.getPosition());
            assertEquals(0, field(startFishing(8, pool.getId()), 13));
            p.packets.clear();
            p.position.set(0, 0, 0);
            p.team.getFishing().tick();
            p.team.getFishing().tick();
            assertEquals(2, p.packets.size());
            checkRemoval(0, traveler);
            assertEquals(original, traveler.getAbilityControlBlock());
            assertEquals(teamOriginal, p.team.getAbilityControlBlock());
        }
    }

    @Test
    void selectedTravelerCanStartWithOnlyTheConfiguredPoolNumber() throws Exception {
        party(10000007, 10000007, 10000003);
        var pool = spawn(3, 133003052, 52001);
        assertEquals(0, field(request(28283, "OGIMKMOEEPE", 2652, "KHOADHAOJGN", 9, pool.getId()), 6));
        var started = startFishing(8, 1001);
        assertEquals(1001, field(started, 12));
        assertEquals(0, field(started, 13));
        exitFishing();
    }

    @Test
    void standaloneStartStillRequiresTheSelectedTravelerAndAnAccessiblePool() throws Exception {
        party(10000007, 10000003, 10000007);
        var pool = spawn(3, 133003052, 52001);
        int id = pool.getId();
        assertEquals(11002, field(request(8846, "JLMEEBPOPAM", 3344, "IJFCLLFGLFL", 8, id), 13));
        var traveler = env.player.getAvatars().getAvatarById(10000007);
        env.player.team.changeAvatar(traveler.getGuid());
        env.player.getOpenStates().put(1410, 0);
        assertEquals(11002, field(request(8846, "JLMEEBPOPAM", 3344, "IJFCLLFGLFL", 8, id), 13));
        env.player.getOpenStates().put(1410, 1);
        assertEquals(0, field(startFishing(8, id), 13));
        assertEquals(0, field(cast(pool.getPosition()), 11));
    }

    @Test
    void startCannotJumpPoolsOrKeepAStalePoolAfterUnload() throws Exception {
        party(10000005, 10000005);
        var pool = spawn(3, 133303151, 151001);
        var other = spawn(3, 133303151, 151002);
        env.player.position.set(pool.getPosition());
        assertEquals(0, field(request(28283, "OGIMKMOEEPE", 2652, "KHOADHAOJGN", 9, pool.getId()), 6));
        env.player.position.set(other.getPosition());
        assertEquals(
                11002, field(request(8846, "JLMEEBPOPAM", 3344, "IJFCLLFGLFL", 8, other.getId()), 13));
        assertEquals(0, field(request(28283, "OGIMKMOEEPE", 2652, "KHOADHAOJGN", 9, other.getId()), 6));
        assertEquals(0, field(startFishing(8, other.getId()), 13));
        scene.removeEntity(other, VisionType.VISION_TYPE_REMOVE);
        assertEquals(11002, field(cast(other.getPosition(), true), 11));
        assertEquals(11001, field(cast(other.getPosition()), 11));
    }

    @Test
    void deadTravelerIsNotRevivedAndDoesNotDisplaceTheActiveCharacter() throws Exception {
        party(10000005, 10000003);
        var p = env.player;
        var previous = p.team.getCurrentAvatarEntity();
        var traveler = p.getAvatars().getAvatarById(10000005);
        traveler.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP, 0);
        var pool = spawn(3, 133003052, 52001);
        assertEquals(
                11002, field(request(28283, "OGIMKMOEEPE", 2652, "KHOADHAOJGN", 9, pool.getId()), 6));
        assertEquals(0f, traveler.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP));
        assertSame(previous, p.team.getCurrentAvatarEntity());
        assertTrue(scene.isInScene(previous));
    }

    @Test
    void directEntryAndAbandonedSessionRestoreTheOriginalActor() throws Exception {
        party(10000005, 10000003);
        var team = env.player.team;
        var previous = team.getCurrentAvatarEntity();
        var pool = spawn(3, 133003052, 52001);
        for (int i = 0; i < 2; i++) {
            env.player.position.set(pool.getPosition());
            dispatch(28283, "OGIMKMOEEPE", 9, pool.getId());
            assertEquals(10000005, team.getCurrentAvatarEntity().getEntityTypeId());
            env.player.position.set(0, 0, 0);
            team.getFishing().tick();
            assertSame(previous, team.getCurrentAvatarEntity());
            assertEquals(1, team.getActiveTeam().size());
            assertEquals(
                    11002, field(request(8846, "JLMEEBPOPAM", 3344, "IJFCLLFGLFL", 8, pool.getId()), 13));
        }
        assertEquals(2, scene.getWeaponEntities().size());
    }

    @Test
    void leavingTheSceneRestoresSelectionWithoutSpawningIntoTheOldScene() throws Exception {
        party(10000005, 10000003, 10000005);
        var p = env.player;
        var pool = spawn(3, 133003052, 52001);
        dispatch(28283, "OGIMKMOEEPE", 9, pool.getId());
        assertEquals(1, p.team.getCurrentCharacterIndex());
        var traveler = p.team.getCurrentAvatarEntity();
        var original = traveler.getAbilityControlBlock();
        var teamOriginal = p.team.getAbilityControlBlock();
        assertEquals(0, field(startFishing(8, pool.getId()), 13));
        p.packets.clear();
        p.team.getFishing().leaveScene();
        assertTrue(p.packets.isEmpty());
        assertEquals(original, traveler.getAbilityControlBlock());
        assertEquals(teamOriginal, p.team.getAbilityControlBlock());
        assertEquals(0, p.team.getCurrentCharacterIndex());
        assertEquals(11001, field(cast(pool.getPosition()), 11));
    }

    @Test
    void enterStartExitUse4_8PacketsAndRejectUnavailablePools() throws Exception {
        party(10000005, 10000005);
        var pool = spawn(3, 133003052, 52001);
        int id = pool.getId();
        var entered = request(28283, "OGIMKMOEEPE", 2652, "KHOADHAOJGN", 9, id);
        assertEquals(id, field(entered, 8));
        assertEquals(0, field(entered, 6));
        var started = startFishing(8, id, 6, 0x04000007);
        assertEquals(id, field(started, 12));
        assertEquals(0, field(started, 13));
        exitFishing();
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
        party(10000007, 10000007);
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
            assertEquals(
                    List.of(env.player.team.getCurrentAvatarEntity()), List.copyOf(scene.entities.values()));
            assertTrue(scene.getLoadedGroups().isEmpty());
            env.player.position.set(3752, 440, 4262);
            scene.checkGroups();
            assertEquals(2, scene.entities.size());
            assertNotSame(pool, scene.getEntityByConfigId(305001, group.id));
        } finally {
            grids.remove(3);
            if (previous != null) grids.put(3, previous);
        }
    }
}
