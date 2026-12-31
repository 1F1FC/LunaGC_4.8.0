package io.grasscutter.protocol48;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.GameResource;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.data.excels.avatar.*;
import emu.grasscutter.data.excels.monster.*;
import emu.grasscutter.data.excels.trial.*;
import emu.grasscutter.data.excels.weapon.*;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.quest.*;
import emu.grasscutter.game.quest.enums.QuestState;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AvatarInfoOuterClass.AvatarInfo;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.GadgetInteractRspOuterClass.GadgetInteractRsp;
import emu.grasscutter.net.proto48.*;
import emu.grasscutter.scripts.SceneScriptManager;
import emu.grasscutter.scripts.data.ScriptArgs;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Future;
import org.junit.jupiter.api.*;
import sun.misc.Unsafe;

class RoleCombatRoomV116Test {
    static final Set<Integer> GADGETS = Set.of(70350503, 70350504, 70350505, 70350506, 70291287);
    static final List<Integer> TRIALS = List.of(6074, 6009, 6006, 6008, 6000, 6059);
    static final List<Integer> AVATARS =
            List.of(10000089, 10000014, 10000002, 10000039, 10000026, 10000076);
    // Client selections in order, with trial config IDs for the opening slots.
    static final List<Integer> OPENING = List.of(6000, 6006, 6074, 6059, 6008, 6009);
    static final List<Integer> NORMAL =
            List.of(10000093, 10000063, 10000062, 10000051, 10000099, 10000073, 10000079, 10000023);
    static final List<Integer> HARD =
            List.of(
                    10000093, 10000075, 10000047, 10000022, 10000003, 10000086, 10000063, 10000062, 10000099,
                    10000073, 10000079, 10000023);
    static final Gson JSON = new Gson();
    static final List<Runnable> RESTORE = new ArrayList<>();
    static Unsafe memory;
    static Descriptors.FileDescriptor schema;

    static JsonArray table(String file) throws Exception {
        return JsonParser.parseString(
                        Files.readString(Path.of("resources/ExcelBinOutput", file + ".json")))
                .getAsJsonArray();
    }

    static <T> void put(Map<Integer, T> map, int id, T value) {
        T old = map.put(id, value);
        RESTORE.add(
                () -> {
                    if (old == null) map.remove(id);
                    else map.put(id, old);
                });
    }

    static <T extends GameResource> void loadTable(
            String name, Class<T> type, Map<Integer, T> map, java.util.function.IntPredicate use)
            throws Exception {
        for (var row : table(name + "ExcelConfigData")) {
            var data = JSON.fromJson(row, type);
            if (!use.test(data.getId())) continue;
            data.onLoad();
            put(map, data.getId(), data);
        }
    }

    @BeforeAll
    static void load() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        var f = Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        memory = (Unsafe) f.get(null);
        schema =
                Descriptors.FileDescriptor.buildFrom(
                        DescriptorProtos.FileDescriptorSet.parseFrom(
                                        Files.readAllBytes(Path.of("protocol/4.8/4.8.descriptor.pb")))
                                .getFile(0),
                        new Descriptors.FileDescriptor[0]);
        for (var row : table("GadgetExcelConfigData")) {
            int id = row.getAsJsonObject().get("id").getAsInt();
            if (GADGETS.contains(id) || id == 70350507 || id == 70350513)
                put(GameData.getGadgetDataMap(), id, JSON.fromJson(row, GadgetData.class));
        }
        for (var row : table("DungeonExcelConfigData")) {
            int id = row.getAsJsonObject().get("id").getAsInt();
            if (!Set.of(149, 150, 151, 156).contains(id)) continue;
            var data = JSON.fromJson(row, RoleCombatEntryProtocolTest.TestDungeon.class);
            int scene = data.getSceneId();
            var lua =
                    Files.readString(Path.of("resources/Scripts/Scene/" + scene + "/scene" + scene + ".lua"));
            data.pos = RoleCombatEntryProtocolTest.vector(lua, "born_pos");
            data.rot = RoleCombatEntryProtocolTest.vector(lua, "born_rot");
            put(GameData.getDungeonDataMap(), id, data);
        }
        for (var row : table("SceneExcelConfigData")) {
            int id = row.getAsJsonObject().get("id").getAsInt();
            if (id >= 48000 && id <= 48003)
                put(
                        GameData.getSceneDataMap(),
                        id,
                        JSON.fromJson(row, emu.grasscutter.data.excels.scene.SceneData.class));
        }
        for (var row : table("DungeonPassExcelConfigData")) {
            var pass =
                    JSON.fromJson(row, emu.grasscutter.data.excels.dungeon.DungeonPassConfigData.class);
            if (pass.getId() == 173) put(GameData.getDungeonPassConfigDataMap(), 173, pass);
        }
        loadTable(
                "TrialAvatar", TrialAvatarData.class, GameData.getTrialAvatarDataMap(), TRIALS::contains);
        loadTable(
                "TrialAvatarTemplate",
                TrialAvatarTemplateData.class,
                GameData.getTrialAvatarTemplateDataMap(),
                id -> true);
        loadTable(
                "TrialReliquary",
                TrialReliquaryData.class,
                GameData.getTrialReliquaryDataMap(),
                id -> true);
        loadTable(
                "Reward",
                RewardData.class,
                GameData.getRewardDataMap(),
                id -> id >= 700001 && id <= 700113);
        var items =
                Set.of(
                        201, 202, 206, 104003, 104338, 104339, 104341, 104342, 104344, 104345, 105003, 107009,
                        115040);
        for (var row : table("MaterialExcelConfigData")) {
            int id = row.getAsJsonObject().get("id").getAsInt();
            if (items.contains(id))
                put(GameData.getItemDataMap(), id, JSON.fromJson(row, ItemData.class));
        }
        var oldCombat = GameData.getConfigGlobalCombat();
        RESTORE.add(() -> GameData.setConfigGlobalCombat(oldCombat));
        GameData.setConfigGlobalCombat(
                JSON.fromJson(
                        Files.readString(Path.of("resources/BinOutput/Common/ConfigGlobalCombat.json")),
                        emu.grasscutter.data.binout.config.ConfigGlobalCombat.class));
        var monsters =
                Set.of(
                        24010101, 24020401, 24020201, 24020301, 24030201, 24010301, 22050201, 22010101,
                        21030201, 20011301, 24066201, 24065101, 24065401, 26120101, 26120201, 26120401,
                        26120301, 26090201, 26090601, 26090501, 26090101, 26090401, 23060201, 23010301,
                        23010601, 23010501, 26180101, 25070101, 25020201, 25030201, 25060101, 25030301,
                        25010701, 23020101, 24065201, 24065701, 26170101, 26050601, 26051001, 26051101,
                        24030301);
        loadTable(
                "MonsterAffix",
                MonsterAffixData.class,
                GameData.getMonsterAffixDataMap(),
                Set.of(2001, 40602, 40603)::contains);
        loadTable("Monster", MonsterData.class, GameData.getMonsterDataMap(), monsters::contains);
        loadTable(
                "MonsterCurve",
                MonsterCurveData.class,
                GameData.getMonsterCurveDataMap(),
                Set.of(74, 79, 84, 89, 91, 94)::contains);
        loadTable("AvatarCurve", AvatarCurveData.class, GameData.getAvatarCurveDataMap(), id -> true);
        loadTable(
                "WeaponCurve", WeaponCurveData.class, GameData.getWeaponCurveDataMap(), id -> id == 80);
        loadTable("AvatarSkill", AvatarSkillData.class, GameData.getAvatarSkillDataMap(), id -> true);
        var loadedAvatars = new HashSet<>(AVATARS);
        loadedAvatars.addAll(NORMAL);
        loadedAvatars.addAll(HARD);
        loadedAvatars.addAll(List.of(10000037, 10000035, 10000095));
        loadedAvatars.add(10000016); // Diluc is neither seasonal nor invited.
        loadTable(
                "AvatarSkillDepot",
                AvatarSkillDepotData.class,
                GameData.getAvatarSkillDepotDataMap(),
                id -> loadedAvatars.contains(10000000 + id / 100));
        loadTable("Avatar", AvatarData.class, GameData.getAvatarDataMap(), loadedAvatars::contains);
        loadTable(
                "Weapon",
                ItemData.class,
                GameData.getItemDataMap(),
                Set.of(11401, 13401, 14401, 15401)::contains);
        loadTable(
                "Reliquary",
                ItemData.class,
                GameData.getItemDataMap(),
                Set.of(81514, 81524, 81534, 81544, 81554)::contains);
    }

    @AfterAll
    static void restore() {
        RESTORE.forEach(Runnable::run);
    }

    static class Tester extends Player {
        final List<BasePacket> packets = new ArrayList<>();
        int saves;
        int rank = 60;
        final TeamManager teams = new TeamManager(this);

        @Override
        public TeamManager getTeamManager() {
            return teams;
        }

        @Override
        public void sendPacket(BasePacket p) {
            packets.add(p);
        }

        @Override
        public void save() {
            saves++;
        }

        @Override
        public int getLevel() {
            return rank;
        }
    }

    static class Session extends GameSession {
        Tester player;

        Session() {
            super(null);
        }

        @Override
        public Player getPlayer() {
            return player;
        }

        @Override
        public SessionState getState() {
            return SessionState.ACTIVE;
        }

        @Override
        public void send(BasePacket p) {
            player.sendPacket(p);
        }
    }

    static class Scripts extends SceneScriptManager {
        Room scene;

        @Override
        public Scene getScene() {
            return scene;
        }

        Scripts() {
            super(null);
        }

        @Override
        public emu.grasscutter.scripts.data.SceneConfig getConfig() {
            return null;
        }

        @Override
        public Future<?> callEvent(ScriptArgs args) {
            return null;
        }
    }

    static class StageWorld extends World {
        Map<Integer, Room> rooms;
        boolean reject;
        int transfers;

        @Override
        public List<Player> getPlayers() {
            return List.of(getHost());
        }

        @Override
        public void broadcastPacket(BasePacket packet) {
            getHost().sendPacket(packet);
        }

        StageWorld() {
            super(null);
        }

        @Override
        public Scene getSceneById(int id) {
            return rooms.get(id);
        }

        @Override
        public boolean transferPlayerToScene(
                Player p, emu.grasscutter.game.world.data.TeleportProperties props) {
            transfers++;
            return !reject && super.transferPlayerToScene(p, props);
        }
    }

    static class Room extends Scene {
        StageWorld world;
        int id;
        Scripts scripts;
        Map<Integer, GameEntity> fixtures;
        Map<Integer, GameEntity> weapons;

        @Override
        public Set<emu.grasscutter.scripts.data.SceneGroup> getLoadedGroups() {
            return Set.of();
        }

        List<Player> occupants;

        @Override
        public List<Player> getPlayers() {
            return occupants;
        }

        @Override
        public Map<Integer, GameEntity> getWeaponEntities() {
            return weapons;
        }

        @Override
        public void saveGroups() {}

        List<BasePacket> sent;

        Room() {
            super(null, null);
        }

        @Override
        public World getWorld() {
            return world;
        }

        @Override
        public int getId() {
            return id;
        }

        @Override
        public emu.grasscutter.data.excels.scene.SceneData getSceneData() {
            return GameData.getSceneDataMap().get(id);
        }

        @Override
        public void addPlayer(Player player) {
            occupants.add(player);
            player.setScene(this);
            player.setSceneId(id);
        }

        @Override
        public void removePlayer(Player player) {
            if (player.getTeamManager().getRoleCombatTeam() != null) {
                setDontDestroyWhenEmpty(true);
                super.removePlayer(player);
                return;
            }
            occupants.remove(player);
            player.setScene(null);
        }

        @Override
        public SceneScriptManager getScriptManager() {
            return scripts;
        }

        @Override
        public Map<Integer, GameEntity> getEntities() {
            return fixtures;
        }

        @Override
        public void broadcastPacket(BasePacket packet) {
            sent.add(packet);
        }
    }

    boolean questing;
    Tester player;
    Session session;
    GameServerPacketHandler router;
    Room room;

    @BeforeEach
    void setup() throws Exception {
        questing = GAME_OPTIONS.questing.enabled;
        GAME_OPTIONS.questing.enabled = false;
        player = new Tester();
        player.setUid(1234);
        var world = (StageWorld) memory.allocateInstance(StageWorld.class);
        world.rooms = new HashMap<>();
        for (int id = 48000; id <= 48003; id++) {
            var scene = (Room) memory.allocateInstance(Room.class);
            scene.id = id;
            scene.world = world;
            scene.scripts = (Scripts) memory.allocateInstance(Scripts.class);
            scene.sent = new ArrayList<>();
            scene.fixtures = new HashMap<>();
            scene.occupants = new ArrayList<>();
            scene.weapons = new HashMap<>();
            scene.scripts.scene = scene;
            world.rooms.put(id, scene);
        }
        room = world.rooms.get(48000);
        var host = World.class.getDeclaredField("host");
        host.setAccessible(true);
        host.set(room.world, player);
        player.setWorld(room.world);
        player.setScene(room);
        player.setSceneId(48000);
        session = (Session) memory.allocateInstance(Session.class);
        session.player = player;
        router = (GameServerPacketHandler) memory.allocateInstance(GameServerPacketHandler.class);
        var h = GameServerPacketHandler.class.getDeclaredField("handlers");
        h.setAccessible(true);
        h.set(router, new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerRoleCombatGetInfoReq.class);
        router.registerPacketHandler(HandlerRoleCombatTakeRewardReq.class);
        router.registerPacketHandler(HandlerRoleCombatTakeOneoffRewardReq.class);
        router.registerPacketHandler(HandlerRoleCombatGetTrialAvatarReq.class);
        router.registerPacketHandler(HandlerRoleCombatGetFortuneReq.class);
        router.registerPacketHandler(HandlerRoleCombatSetParamReq.class);
        router.registerPacketHandler(HandlerRoleCombatGetRecordReq.class);
        router.registerPacketHandler(HandlerRoleCombatGetFriendListReq.class);
        router.registerPacketHandler(HandlerRoleCombatRefreshFriendListReq.class);
        router.registerPacketHandler(HandlerRoleCombatGetFriendRentAvatarReq.class);
        router.registerPacketHandler(HandlerRoleCombatStartReq.class);
        router.registerPacketHandler(HandlerRoleCombatRefreshEventReq.class);
        router.registerPacketHandler(HandlerRoleCombatSelectEventReq.class);
        router.registerPacketHandler(HandlerRoleCombatSelectAvatarReq.class);
        router.registerPacketHandler(HandlerRoleCombatEnterRestRoomReq.class);
        router.registerPacketHandler(HandlerRoleCombatChangeTeamReq.class);
        router.registerPacketHandler(HandlerRoleCombatStartGalleryReq.class);
        router.registerPacketHandler(HandlerRoleCombatResetStageReq.class);
        router.registerPacketHandler(HandlerRoleCombatAgainReq.class);
        router.registerPacketHandler(HandlerRoleCombatSurrenderReq.class);
    }

    @AfterEach
    void reset() {
        GAME_OPTIONS.questing.enabled = questing;
    }

    static Object field(Message msg, int tag) {
        return msg.getField(msg.getDescriptorForType().findFieldByNumber(tag));
    }

    @SuppressWarnings("unchecked")
    static List<Message> list(Message msg, int tag) {
        return (List<Message>) field(msg, tag);
    }

    static Message decode(BasePacket packet, int cmd, String type) throws Exception {
        var wire = Protocol48.outbound(packet);
        assertNotNull(wire);
        assertEquals(cmd, wire.getOpcode());
        return DynamicMessage.parseFrom(schema.findMessageTypeByName(type), wire.getData());
    }

    void request(int cmd, int... fields) {
        player.packets.clear();
        var payload = UnknownFieldSet.newBuilder();
        for (int i = 0; i < fields.length; i += 2) payload.mergeVarintField(fields[i], fields[i + 1]);
        router.handle(session, cmd, new byte[0], payload.build().toByteArray());
        assertFalse(player.packets.isEmpty());
    }

    Message last(int cmd, String type) throws Exception {
        return decode(player.packets.get(player.packets.size() - 1), cmd, type);
    }

    private Message findPacket(int cmd, String name) throws Exception {
        var packet =
                player.packets.stream().filter(p -> p.getOpcode() == cmd).findFirst().orElseThrow();
        return decode(packet, cmd, name);
    }

    private void assertEchoes(boolean open) throws Exception {
        var info = findPacket(859, "MFJCBCIJBLM");
        assertTrue(info.getUnknownFields().asMap().isEmpty());
        assertEquals(open ? 2 : 0, field(info, 8));
        var keys = list(info, 3);
        assertEquals(1, keys.size());
        assertEquals(1, field(keys.get(0), 14));
        assertEquals(false, field(keys.get(0), 1));
        assertEquals(false, field(keys.get(0), 5));
        var levels = list(info, 6);
        assertEquals(List.of(1, 2, 3, 4, 5), levels.stream().map(e -> field(e, 5)).toList());
        for (var level : levels) {
            assertEquals(false, field(level, 4));
            assertEquals(false, field(level, 14));
        }
    }

    @Test
    void paintingUsesFloorTransformAndSynchronizesTheKeyObjective() throws Exception {
        ActivityEntryMessages48.sendSchedule(player);
        var brief = (Message) field(findPacket(8638, "CJBHKGPJMMO"), 10);
        assertEquals(0, field(brief, 1366)); // Echoes access must not fabricate first clears.
        assertEchoes(true);
        RoleCombatRoom48.enter(player);
        var appear = decode(room.sent.get(0), 21014, "LHNIPONJCPF");
        var prop =
                list(appear, 8).stream()
                        .map(e -> (Message) field(e, 13))
                        .filter(e -> field(e, 1).equals(70291287))
                        .findFirst()
                        .orElseThrow();
        assertEquals(1012, field(prop, 3));
        assertEquals(201, field(prop, 6));
        assertEquals(true, field(prop, 10));
        var painting =
                room.fixtures.values().stream()
                        .map(EntityGadget.class::cast)
                        .filter(e -> e.getGadgetId() == 70291287)
                        .findFirst()
                        .orElseThrow();
        assertTrue(painting.getPosition().equal3d(new Position(48.110001f, 0.452f, 43.605999f)));
        assertEquals(302.411f, painting.getRotation().getY(), 0.001f);
        player.getPosition().set(painting.getPosition());
        for (int i = 0; i < 2; i++) {
            player.packets.clear();
            painting.onInteract(player, GadgetInteractReq.newBuilder().setGadgetId(70291287).build());
            assertEquals(0, GadgetInteractRsp.parseFrom(player.packets.get(0).getData()).getRetcode());
            assertEchoes(true);
        }
        assertEquals(0, player.saves);
    }

    @Test
    void echoesRespectRankAndQuestMode() throws Exception {
        player.rank = 34;
        ActivityEntryMessages48.sendSchedule(player);
        var brief = (Message) field(findPacket(8638, "CJBHKGPJMMO"), 10);
        assertEquals(0, field(brief, 1366));
        assertEchoes(false);
        RoleCombatRoom48.enter(player);
        var appear = decode(room.sent.get(0), 21014, "LHNIPONJCPF");
        var prop =
                list(appear, 8).stream()
                        .map(e -> (Message) field(e, 13))
                        .filter(e -> field(e, 1).equals(70291287))
                        .findFirst()
                        .orElseThrow();
        assertEquals(0, field(prop, 6));
        assertEquals(false, field(prop, 10));
        player.rank = 35;
        assertTrue(RoleCombatRoom48.echoesOpen(player));
        GAME_OPTIONS.questing.enabled = true;
        player.getOpenStates().put(4700, 1);
        assertFalse(RoleCombatRoom48.echoesOpen(player));
        player.getOpenStates().put(4805, 1);
        assertTrue(RoleCombatRoom48.echoesOpen(player));
    }

    @Test
    void surrenderAtBookClearsSavedRunAndAllowsANewPerformance() throws Exception {
        addBackup();
        raw(25653, startPayload(5, TRIALS, BACKUP));
        player.setSceneLoadState(Player.SceneLoadState.LOADED);
        var run = ActivityEntryMessages48.currentRun(player);
        assertNotNull(run);
        var owned = player.getAvatars().getAvatarCount();
        request(8895);
        assertEquals(1, room.world.transfers);
        assertFalse(room.isDontDestroyWhenEmpty());
        assertEquals(48000, player.getSceneId());
        assertEquals(Player.SceneLoadState.LOADING, player.getSceneLoadState());
        var rsp = findPacket(3116, "BNDFAJBLFBJ");
        assertEquals(0, field(rsp, 1));
        assertEquals(5, field(rsp, 7));
        assertEquals(0, field(rsp, 10));
        assertEquals(List.of(), field(rsp, 2));
        assertTrue(player.packets.stream().anyMatch(PacketPlayerEnterSceneNotify.class::isInstance));
        var removal =
                player.packets.stream()
                        .filter(PacketAvatarDelNotify.class::isInstance)
                        .findFirst()
                        .orElseThrow();
        var removed =
                emu.grasscutter.net.proto.AvatarDelNotifyOuterClass.AvatarDelNotify.parseFrom(
                                removal.getData())
                        .getAvatarGuidListList();
        assertEquals(run.opening().stream().map(m -> m.guid()).toList(), removed);
        assertEquals(owned, player.getAvatars().getAvatarCount());
        assertNull(player.getPlayerProgress().getRoleCombatRun());
        assertNull(ActivityEntryMessages48.currentRun(player));
        assertEquals(0, field((Message) field(findPacket(8638, "CJBHKGPJMMO"), 10), 12));
        assertIdleRun(last(5954, "LHJPFGEMAJL"));
        assertEquals(1, player.saves);
        request(8895);
        assertNotEquals(0, field(last(3116, "BNDFAJBLFBJ"), 1));
        assertEquals(1, room.world.transfers);
        assertEquals(1, player.saves);
        player.setSceneLoadState(Player.SceneLoadState.LOADED);
        request(23928);
        assertIdleRun(last(1892, "OAOCHBHBPAP"));
        reconnectWith(player.getPlayerProgress().getRoleCombatRun(), List.of());
        addBackup();
        ActivityEntryMessages48.sendSchedule(player);
        assertIdleRun(last(5954, "LHJPFGEMAJL"));
        raw(25653, startPayload(5, TRIALS, BACKUP));
        assertEquals(0, field(last(503, "PPILHCDBENO"), 3));
        assertNotNull(ActivityEntryMessages48.currentRun(player));
    }

    @Test
    void surrenderDuringBattleCancelsOnlyAfterAcceptedTransfer() throws Exception {
        var stage = enterFight(7, true, 0);
        submitTeam(AVATARS.subList(0, 4));
        request(23525);
        var battle = stage.getChallenge();
        var saved = player.getPlayerProgress().getRoleCombatRun();
        request(8895, 1, 1);
        assertNotEquals(0, field(last(3116, "BNDFAJBLFBJ"), 1));
        assertEquals(1, room.world.transfers);
        room.world.reject = true;
        request(8895);
        assertNotEquals(0, field(last(3116, "BNDFAJBLFBJ"), 1));
        assertTrue(battle.inProgress());
        assertSame(saved, player.getPlayerProgress().getRoleCombatRun());
        assertEquals(0, player.saves);
        room.world.reject = false;
        request(8895);
        assertEquals(7, field(findPacket(3116, "BNDFAJBLFBJ"), 7));
        assertSame(room, player.getScene());
        assertFalse(battle.inProgress());
        assertNull(player.getTeamManager().getRoleCombatTeam());
        assertNull(player.getPlayerProgress().getRoleCombatRun());
        assertTrue(player.packets.stream().noneMatch(p -> p.getOpcode() == 1764));
        assertIdleRun(last(5954, "LHJPFGEMAJL"));
        assertEquals(1, player.saves);
    }

    @Test
    void roomSpawnsOnceWithInteractiveNativeEntities() throws Exception {
        RoleCombatRoom48.enter(player);
        RoleCombatRoom48.enter(player);
        assertEquals(5, room.fixtures.size());
        assertEquals(1, room.sent.size());
        var appear = decode(room.sent.get(0), 21014, "LHNIPONJCPF");
        var ids = new HashSet<>();
        var configs = new HashSet<>();
        for (var raw : list(appear, 8)) {
            var g = (Message) field(raw, 13);
            assertTrue(ids.add(field(g, 1)));
            assertEquals(248000001, field(g, 2));
            assertTrue(configs.add(field(g, 3)));
            assertEquals(true, field(g, 10));
            if (field(g, 1).equals(70350503)) assertEquals(1002, field(g, 3));
        }
        assertEquals(GADGETS, ids);
        for (var entity : room.fixtures.values()) {
            var gadget = (EntityGadget) entity;
            player.getPosition().set(gadget.getPosition());
            player.packets.clear();
            gadget.onInteract(
                    player, GadgetInteractReq.newBuilder().setGadgetId(gadget.getGadgetId()).build());
            var rsp = GadgetInteractRsp.parseFrom(player.packets.get(0).getData());
            assertEquals(0, rsp.getRetcode());
            assertEquals(15, rsp.getInteractTypeValue());
            assertEquals(gadget.getId(), rsp.getGadgetEntityId());
            assertNotNull(Protocol48.outbound(player.packets.get(0)));
        }
        assertEquals(5, room.fixtures.size());
        assertEquals(0, player.saves);
    }

    @Test
    void noSpawnsOutsideRoomAndNoRemoteInteraction() throws Exception {
        player.setSceneId(3);
        RoleCombatRoom48.enter(player);
        assertTrue(room.fixtures.isEmpty());
        player.setSceneId(48000);
        RoleCombatRoom48.enter(player);
        player.getPosition().set(0, 0, 0);
        ((EntityGadget) room.fixtures.values().iterator().next())
                .onInteract(player, GadgetInteractReq.getDefaultInstance());
        assertNotEquals(0, GadgetInteractRsp.parseFrom(player.packets.get(0).getData()).getRetcode());
        assertEquals(5, room.fixtures.size());
    }

    @Test
    void wolfQuestIsOnlyAClientSnapshot() throws Exception {
        new HandlerEnterSceneReadyReq().handle(session, new byte[0], new byte[0]);
        assertEquals(3, player.packets.size());
        var notice = decode(player.packets.get(1), 22545, "AEKCIJLFILB");
        for (int id : List.of(7067602, 7067803)) {
            var rows = list(notice, 4).stream().filter(q -> field(q, 1).equals(id)).toList();
            assertEquals(1, rows.size());
            assertEquals(3, field(rows.get(0), 2));
            assertEquals(id / 100, field(rows.get(0), 6));
        }
        assertTrue(list(notice, 4).stream().noneMatch(q -> field(q, 1).equals(7067701)));
        assertTrue(player.getQuestManager().getMainQuests().isEmpty());
        assertEquals(0, player.saves);
    }

    @Test
    void noRoomQuestsInOtherScenes() {
        player.setSceneId(3);
        new HandlerEnterSceneReadyReq().handle(session, new byte[0], new byte[0]);
        assertEquals(2, player.packets.size());
        assertInstanceOf(PacketEnterSceneReadyRsp.class, player.packets.get(1));
        assertTrue(RoleCombatRoom48.missingStory(player).isEmpty());
    }

    @Test
    void doNotSupersedeActiveIntroduction() {
        var intro = new GameQuest();
        intro.setState(QuestState.QUEST_STATE_UNFINISHED);
        player
                .getQuestManager()
                .getMainQuests()
                .put(
                        70676,
                        new GameMainQuest() {
                            @Override
                            public Map<Integer, GameQuest> getChildQuests() {
                                return Map.of(7067602, intro);
                            }
                        });
        assertTrue(RoleCombatRoom48.missingStory(player).isEmpty());
    }

    @Test
    void opensRealStateWithoutQuestProgress() throws Exception {
        var previous = new ArrayList<>(GameData.getOpenStateList());
        try {
            GameData.getOpenStateList().clear();
            for (var row : table("OpenStateConfigData")) {
                var state = JSON.fromJson(row, OpenStateData.class);
                if (state.getId() == 4700 || state.getId() == 4805) state.onLoad();
            }
            player.getProgressManager().tryUnlockOpenStates(false);
            var open = decode(new PacketOpenStateUpdateNotify(player), 7645, "DFLJNLJIFEM");
            assertTrue(
                    list(open, 11).stream().anyMatch(e -> field(e, 1).equals(4700) && field(e, 2).equals(1)));
            assertTrue(player.getQuestManager().getMainQuests().isEmpty());
        } finally {
            GameData.getOpenStateList().clear();
            GameData.getOpenStateList().addAll(previous);
        }
    }

    @Test
    void respectsNormalQuestMode() throws Exception {
        GAME_OPTIONS.questing.enabled = true;
        RoleCombatRoom48.enter(player);
        ActivityEntryMessages48.sendSchedule(player);
        assertTrue(player.packets.isEmpty());
        assertTrue(room.fixtures.isEmpty());
        assertTrue(RoleCombatRoom48.missingStory(player).isEmpty());
        request(23928);
        assertEquals(1620, field(last(1892, "OAOCHBHBPAP"), 11));
        player.getOpenStates().put(4700, 1);
        request(23928);
        assertEquals(4, field((Message) field(last(1892, "OAOCHBHBPAP"), 7), 3));
    }

    @Test
    void monthlyWindowAndInfoQuery() throws Exception {
        var reset = Instant.parse("2027-01-31T20:00:00Z");
        var before =
                (Message)
                        field(
                                decode(
                                        ActivityEntryMessages48.snapshot(player, reset.minusSeconds(1)),
                                        8638,
                                        "CJBHKGPJMMO"),
                                10);
        var after =
                (Message)
                        field(decode(ActivityEntryMessages48.snapshot(player, reset), 8638, "CJBHKGPJMMO"), 10);
        assertEquals((int) reset.getEpochSecond(), field(before, 15));
        assertEquals(field(before, 15), field(after, 1235));
        assertEquals(28 * 86400, (int) field(after, 15) - (int) field(after, 1235));
        request(23928, 4, 1);
        var rsp = last(1892, "OAOCHBHBPAP");
        assertEquals(0, field(rsp, 11));
        assertEquals(4, field((Message) field(rsp, 7), 3));
        assertIdleRun(rsp);
    }

    @Test
    void previewMatchesAllSixTrialsAndDoesNotAddAvatars() throws Exception {
        request(20463, 9, 1);
        var rsp = last(26658, "KJHPIPHNCHO");
        assertEquals(0, field(rsp, 13));
        var avatars = list(rsp, 4);
        assertEquals(6, avatars.size());
        for (int i = 0; i < 6; i++) {
            var avatar = avatars.get(i);
            assertEquals(AVATARS.get(i), field(avatar, 1));
            assertEquals(TRIALS.get(i), field((Message) field(avatar, 9), 1));
            assertTrue((int) field(avatar, 11) > 0);
        }
        assertEquals(0, player.saves);
        assertEquals(1, player.packets.size());
        assertTrue(player.getAvatars().getAvatars().isEmpty());
    }

    @Test
    void openingSelectionLoadsSixCompleteTrialAvatarsAndSupportList() throws Exception {
        var guids = new HashSet<Long>();
        for (int attempt = 0; attempt < 2; attempt++) {
            request(20463, 9, 1);
            assertEquals(1, player.packets.size());
            var reply = last(26658, "KJHPIPHNCHO");
            assertEquals(0, field(reply, 13));
            var avatars = list(reply, 4);
            assertEquals(6, avatars.size());
            for (int i = 0; i < avatars.size(); i++) {
                var raw = avatars.get(i);
                var info = AvatarInfo.parseFrom(Protocol48.inbound("AvatarInfo", raw.toByteArray()));
                assertEquals(AVATARS.get(i), info.getAvatarId());
                assertEquals(TRIALS.get(i), info.getTrialAvatarInfo().getTrialAvatarId());
                assertEquals(2, info.getAvatarType());
                assertTrue(info.getGuid() != 0 && guids.add(info.getGuid()));
                var depot = GameData.getAvatarSkillDepotDataMap().get(info.getSkillDepotId());
                depot
                        .getSkillsAndEnergySkill()
                        .forEach(
                                skill -> assertEquals(6, info.getSkillLevelMap().get(skill), "skill " + skill));
                assertTrue(info.getFightPropMap().getOrDefault(2000, 0f) > 1000f);
                assertEquals(info.getFightPropMap().get(2000), info.getFightPropMap().get(1010));
                assertTrue(info.getFightPropMap().getOrDefault(2001, 0f) > 0);
                assertTrue(info.getFightPropMap().getOrDefault(2002, 0f) > 0);
                assertTrue(info.hasFetterInfo());
                assertEquals(0, info.getPendingPromoteRewardListCount());
                var equips = info.getTrialAvatarInfo().getTrialEquipListList();
                assertEquals(6, equips.size());
                assertEquals(6, info.getEquipGuidListCount());
                assertEquals(1, equips.stream().filter(e -> e.getEquip().hasWeapon()).count());
                assertEquals(5, equips.stream().filter(e -> e.getEquip().hasReliquary()).count());
                for (var item : equips) {
                    assertTrue(item.getGuid() != 0 && guids.add(item.getGuid()));
                    assertTrue(info.getEquipGuidListList().contains(item.getGuid()));
                    if (item.getEquip().hasWeapon()) {
                        assertEquals(80, item.getEquip().getWeapon().getLevel());
                        assertEquals(
                                GameData.getAvatarDataMap().get(info.getAvatarId()).getInitialWeapon() / 1000,
                                item.getItemId() / 1000);
                    } else {
                        var relic = item.getEquip().getReliquary();
                        assertTrue(relic.getMainPropId() > 0);
                        assertEquals(9, relic.getAppendPropIdListCount());
                    }
                }
            }
            request(27282);
            var support = last(1880, "PFAALNJPIPP");
            assertEquals(0, field(support, 4));
            assertTrue(list(support, 11).isEmpty());
            assertTrue(player.getInventory().getItems().isEmpty());
            assertTrue(player.getAvatars().getAvatars().isEmpty());
            assertEquals(0, player.saves);
        }
    }

    @Test
    void missingTrialGearReturnsAnErrorWithoutPartialRosterAndAllowsRetry() throws Exception {
        var items = GameData.getItemDataMap();
        var missing = items.remove(81554);
        try {
            request(20463, 9, 1);
            var reply = last(26658, "KJHPIPHNCHO");
            assertNotEquals(0, field(reply, 13));
            assertTrue(list(reply, 4).isEmpty());
            assertEquals(1, player.packets.size());
        } finally {
            items.put(81554, missing);
        }
        request(20463);
        assertEquals(6, list(last(26658, "KJHPIPHNCHO"), 4).size());
    }

    @Test
    void fortuneIsStableAndSelectionsArePerPlayer() throws Exception {
        request(7338);
        var first = (Message) field(decode(player.packets.get(0), 8638, "CJBHKGPJMMO"), 10);
        assertTrue((int) field(first, 5) > 0 && (int) field(first, 5) <= 40);
        assertEquals(0, field(last(25403, "NKKICDIJDHH"), 14));
        request(7338);
        assertEquals(
                field(first, 5),
                field((Message) field(decode(player.packets.get(0), 8638, "CJBHKGPJMMO"), 10), 5));
        assertEquals(1, player.saves);
        request(24662, 1103, 8);
        assertEquals(8, field(last(7215, "OFKBCPPABDF"), 1407));
        request(23928);
        assertEquals(8, field((Message) field(last(1892, "OAOCHBHBPAP"), 7), 1076));
        request(24662, 1103, 99);
        assertNotEquals(0, field(last(7215, "OFKBCPPABDF"), 5));
        assertEquals(8, player.getPlayerProgress().getRoleCombatBgm());
        assertEquals(0, new Tester().getPlayerProgress().getRoleCombatBgm());
    }

    @Test
    void inviteRefreshAndBorrowAlwaysAnswerAndCanBeRetried() throws Exception {
        request(27282);
        for (int i = 0; i < 2; i++) {
            request(24903);
            assertEquals(1, player.packets.size());
            var friends = last(1880, "PFAALNJPIPP");
            assertEquals(0, field(friends, 4));
            assertTrue(list(friends, 11).isEmpty());
            request(66, 12, i);
            var empty = last(22757, "OIELNOEMACC");
            assertEquals(i == 1, field(empty, 7));
            assertEquals(0, field(empty, 8));
            assertTrue(list(empty, 9).isEmpty());
        }
        // A cached friend selection can outlive the current (empty) support list.
        raw(66, new byte[] {0x3a, 2, 0x20, 1, 0x60, 1});
        var stale = last(22757, "OIELNOEMACC");
        assertEquals(true, field(stale, 7));
        assertEquals(1623, field(stale, 8));
        assertTrue(list(stale, 9).isEmpty());
        raw(66, new byte[] {0x60, 1, 0x3a, 2});
        var bad = last(22757, "OIELNOEMACC");
        assertNotEquals(0, field(bad, 8));
        assertEquals(true, field(bad, 7));
        request(24903);
        assertEquals(0, field(last(1880, "PFAALNJPIPP"), 4));
        assertEquals(0, player.saves);
    }

    void raw(int cmd, byte[] payload) {
        player.packets.clear();
        router.handle(session, cmd, new byte[0], payload);
        assertFalse(player.packets.isEmpty(), "No response for " + cmd);
    }

    static final List<Integer> BACKUP = List.of(10000073, 10000038, 10000091, 10000096);

    private byte[] startPayload(int difficulty, List<Integer> opening, List<Integer> backup) {
        var type = schema.findMessageTypeByName("PCAEPGJNNCL");
        var request = DynamicMessage.newBuilder(type).setField(type.findFieldByNumber(12), difficulty);
        var row = type.findFieldByNumber(13);
        var avatar = row.getMessageType();
        for (int id : opening) {
            request.addRepeatedField(
                    row,
                    DynamicMessage.newBuilder(avatar)
                            .setField(avatar.findFieldByNumber(1), true)
                            .setField(avatar.findFieldByNumber(AVATARS.contains(id) ? 10 : 9), id)
                            .build());
        }
        for (int id : backup) {
            request.addRepeatedField(
                    row,
                    DynamicMessage.newBuilder(avatar).setField(avatar.findFieldByNumber(10), id).build());
        }
        return request.build().toByteArray();
    }

    private void addBackup() {
        for (int id : BACKUP) {
            var avatar =
                    new emu.grasscutter.game.avatar.Avatar() {
                        @Override
                        public int getAvatarId() {
                            return id;
                        }
                    };
            avatar.setLevel(80);
            avatar.setOwner(player);
            player.getAvatars().getAvatars().put(id, avatar);
        }
    }

    private void addOwned(List<Integer> ids) {
        for (int id : ids) {
            var avatar = new emu.grasscutter.game.avatar.Avatar(id);
            avatar.setLevel(80);
            avatar.setOwner(player);
            player.getAvatars().getAvatars().put(id, avatar);
        }
    }

    private void assertTrialMirrors(Message run, List<Message> previews, List<Integer> trials)
            throws Exception {
        var packet =
                player.packets.stream().filter(p -> p.getOpcode() == 920).findFirst().orElseThrow();
        var mirrors = list(decode(packet, 920, "NIPEOHLOLEE"), 6);
        assertEquals(trials.size(), mirrors.size());
        var guids = new HashSet<Long>();
        for (var row : previews) {
            var preview = AvatarInfo.parseFrom(Protocol48.inbound("AvatarInfo", row.toByteArray()));
            guids.add(preview.getGuid());
            guids.addAll(preview.getEquipGuidListList());
        }
        var slots =
                list(run, 2).stream()
                        .filter(slot -> ((Descriptors.EnumValueDescriptor) field(slot, 5)).getNumber() == 2)
                        .toList();
        assertEquals(trials.size(), slots.size());
        for (int i = 0; i < trials.size(); i++) {
            var mirror =
                    AvatarInfo.parseFrom(Protocol48.inbound("AvatarInfo", mirrors.get(i).toByteArray()));
            assertEquals(3, mirror.getAvatarType());
            assertEquals(trials.get(i), mirror.getTrialAvatarInfo().getTrialAvatarId());
            assertEquals(AVATARS.get(TRIALS.indexOf(trials.get(i))), mirror.getAvatarId());
            assertEquals(mirror.getGuid(), field(slots.get(i), 13));
            assertEquals(0, field(slots.get(i), 3), "No vigor spent before the first fight");
            assertTrue(
                    mirror.getGuid() != 0 && guids.add(mirror.getGuid()),
                    "Preview GUIDs are discarded on close");
            assertTrue(mirror.getFightPropMap().getOrDefault(2000, 0f) > 1000f);
            assertEquals(6, mirror.getTrialAvatarInfo().getTrialEquipListCount());
            assertEquals(6, mirror.getEquipGuidListCount());
            for (var item : mirror.getTrialAvatarInfo().getTrialEquipListList()) {
                assertTrue(item.getGuid() != 0 && guids.add(item.getGuid()));
                assertTrue(mirror.getEquipGuidListList().contains(item.getGuid()));
            }
        }
    }

    @Test
    void mixedCastSurvivesClosingAndReloadingPreviewsWithoutTouchingOwnedAvatars() throws Exception {
        addOwned(AVATARS);
        addBackup();
        request(20463);
        var previews = list(last(26658, "KJHPIPHNCHO"), 4);
        var opening = new ArrayList<>(TRIALS);
        opening.set(0, AVATARS.get(0));
        var start = startPayload(5, opening, BACKUP);
        raw(25653, start);
        var run = notifiedRun();
        assertTrialMirrors(run, previews, TRIALS.subList(1, 6));
        var owned = player.getAvatars().getAvatarById(AVATARS.get(0)).getGuid();
        assertEquals(owned, field(list(run, 2).get(0), 13));
        request(20463);
        request(23928);
        assertEquals(run, field(last(1892, "OAOCHBHBPAP"), 14));
        raw(25653, startPayload(5, AVATARS, BACKUP));
        assertEquals(0, field(last(503, "PPILHCDBENO"), 3));
        var deletion =
                player.packets.stream()
                        .filter(PacketAvatarDelNotify.class::isInstance)
                        .findFirst()
                        .orElseThrow();
        assertEquals(
                list(run, 2).subList(1, 6).stream().map(m -> field(m, 13)).toList(),
                field(decode(deletion, 629, "MPMLHJNGJPA"), 7));
        assertTrue(player.packets.stream().noneMatch(p -> p.getOpcode() == 920));
        assertEquals(10, player.getAvatars().getAvatarCount());
        assertTrue(player.getInventory().getItems().isEmpty());
        assertEquals(0, player.saves);
    }

    @Test
    void openingAndRerolledCardsShowConfiguredFlowerRewardEvenOnReopen() throws Exception {
        addBackup();
        raw(25653, startPayload(5, TRIALS, BACKUP));
        assertEventPage(notifiedRun(), List.of(121, 122, 123), 1);
        request(24024, 1, 1);
        assertEventPage(notifiedRun(), List.of(124, 125, 121), 0);
        request(23928);
        assertEventPage((Message) field(last(1892, "OAOCHBHBPAP"), 14), List.of(124, 125, 121), 0);
    }

    @Test
    void cancelledExitKeepsFightAndSuccessfulExitKeepsRerollSpentAcrossLogin() throws Exception {
        addOwned(HARD);
        raw(25653, startPayload(7, OPENING, HARD));
        request(24024, 1, 1);
        request(21134, 12, 1);
        var selected = notifiedRun();
        var saved = player.getPlayerProgress().getRoleCombatRun();
        room.world.reject = true;
        player.packets.clear();
        quitStage();
        assertEquals(48003, player.getSceneId());
        assertSame(saved, player.getPlayerProgress().getRoleCombatRun());
        assertTrue(player.packets.isEmpty());
        request(23928);
        assertEquals(selected, field(last(1892, "OAOCHBHBPAP"), 14));
        room.world.reject = false;
        player.packets.clear();
        assertTrue(RoleCombatRoom48.enterRestRoom(player));
        assertEquals(48000, player.getSceneId());
        assertEventPage(notifiedRun(), List.of(124, 125, 121), 0);
        reconnectWith(player.getPlayerProgress().getRoleCombatRun(), HARD);
        ActivityEntryMessages48.sendSchedule(player);
        ActivityEntryMessages48.resumePendingStage(player);
        assertEquals(48000, player.getSceneId());
        assertEventPage(notifiedRun(), List.of(124, 125, 121), 0);
        request(24024, 1, 1);
        assertEquals(1619, field(last(4990, "EOCOOGHGBLI"), 1));
        request(21134, 12, 2);
        assertSelectedFight(notifiedRun(), 2, 121);
        assertEquals(48003, player.getSceneId());
    }

    @Test
    void reconnectCanStartWithoutASecondTrialRequest() throws Exception {
        // A reconnected client went straight from support prefetch to Start, with no 20463.
        addOwned(HARD);
        request(27282);
        byte[] start = startPayload(7, OPENING, HARD);
        raw(25653, start);
        assertEquals(0, field(last(503, "PPILHCDBENO"), 3));
        assertEquals(
                List.of(26658, 8638, 920, 5954, 503),
                player.packets.stream().map(BasePacket::getOpcode).toList());
        var previews = list(decode(player.packets.get(0), 26658, "KJHPIPHNCHO"), 4);
        var run = notifiedRun();
        assertTrialMirrors(run, previews, OPENING);
        assertEquals(HARD, list(run, 11).stream().map(a -> field(a, 5)).toList());
        raw(25653, start);
        assertEquals(
                List.of(8638, 5954, 503), player.packets.stream().map(BasePacket::getOpcode).toList());
        assertEquals(run, field(decode(player.packets.get(1), 5954, "LHJPFGEMAJL"), 14));
        assertEquals(HARD.size(), player.getAvatars().getAvatarCount());
        assertTrue(player.getInventory().getItems().isEmpty());
        assertEquals(0, player.saves);
    }

    @Test
    void reconnectPreservesOwnedOpeningGuidsAndReserveOrder() throws Exception {
        var owned = List.of(10000026, 10000002, 10000089, 10000076, 10000039, 10000014);
        var reserves = new ArrayList<>(HARD.subList(0, 8));
        reserves.addAll(List.of(10000051, 10000037, 10000035, 10000095));
        addOwned(owned);
        addOwned(reserves);
        raw(25653, startPayload(7, owned, reserves));
        assertEquals(0, field(last(503, "PPILHCDBENO"), 3));
        request(23928);
        var run = (Message) field(last(1892, "OAOCHBHBPAP"), 14);
        assertEquals(
                owned.stream().map(id -> player.getAvatars().getAvatarById(id).getGuid()).toList(),
                list(run, 2).stream().map(a -> field(a, 13)).toList());
        assertEquals(reserves, list(run, 11).stream().map(a -> field(a, 5)).toList());
        assertEquals(18, player.getAvatars().getAvatarCount());
        assertEquals(0, player.saves);
    }

    @Test
    void invalidReconnectDoesNotPublishTrialsOrStartARun() throws Exception {
        addOwned(HARD);
        for (var payload :
                List.of(
                        startPayload(7, List.of(9999, 6006, 6074, 6059, 6008, 6009), HARD),
                        startPayload(6, OPENING, HARD),
                        startPayload(1, OPENING, HARD))) {
            raw(25653, payload);
            assertEquals(1, player.packets.size());
            assertNotEquals(0, field(last(503, "PPILHCDBENO"), 3));
        }
        request(23928);
        assertIdleRun(last(1892, "OAOCHBHBPAP"));
    }

    @Test
    void currentGuestsAreAcceptedWithExistingTrialsAtEveryDifficulty() throws Exception {
        request(20463);
        addOwned(HARD);
        addOwned(List.of(10000051));
        for (var reserves : List.of(NORMAL.subList(4, 8), NORMAL, HARD)) {
            int difficulty = 4 + reserves.size() / 4;
            raw(25653, startPayload(difficulty, OPENING, reserves));
            assertEquals(0, field(last(503, "PPILHCDBENO"), 3), "difficulty " + difficulty);
            assertEquals(
                    difficulty == 5 ? List.of(8638, 920, 5954, 503) : List.of(8638, 5954, 503),
                    player.packets.stream().map(BasePacket::getOpcode).toList());
            var run = notifiedRun();
            assertEquals(reserves, list(run, 11).stream().map(a -> field(a, 5)).toList());
        }
    }

    @Test
    void uninvitedOrUnderlevelledReservesRemainIneligible() throws Exception {
        request(20463);
        addOwned(List.of(10000016, 10000099, 10000073, 10000079, 10000023));
        raw(25653, startPayload(5, OPENING, List.of(10000016, 10000073, 10000079, 10000023)));
        assertNotEquals(0, field(last(503, "PPILHCDBENO"), 3));
        player.getAvatars().getAvatarById(10000099).setLevel(59);
        raw(25653, startPayload(5, OPENING, NORMAL.subList(4, 8)));
        assertEquals(1604, field(last(503, "PPILHCDBENO"), 3));
        assertEquals(0, player.saves);
    }

    @Test
    void startPublishesTheSameSelectionBeforeAcknowledgingAndHandlesReopen() throws Exception {
        request(20463, 9, 1);
        var trials = list(last(26658, "KJHPIPHNCHO"), 4);
        addBackup();
        var start = startPayload(5, TRIALS, BACKUP);
        for (int attempt = 0; attempt < 2; attempt++) {
            raw(25653, start);
            assertEquals(
                    attempt == 0 ? List.of(8638, 920, 5954, 503) : List.of(8638, 5954, 503),
                    player.packets.stream().map(BasePacket::getOpcode).toList());
            assertEquals(0, field(last(503, "PPILHCDBENO"), 3));
            var schedule = (Message) field(decode(player.packets.get(0), 8638, "CJBHKGPJMMO"), 10);
            assertEquals(5, field(schedule, 12));
            var run = notifiedRun();
            assertEquals(2, ((Descriptors.EnumValueDescriptor) field(run, 8)).getNumber());
            assertEquals(100, field(run, 1));
            assertEquals(1, field(run, 15));
            if (attempt == 0) assertTrialMirrors(run, trials, TRIALS);
            assertEquals(BACKUP, list(run, 11).stream().map(a -> field(a, 5)).toList());
            assertEventPage(run, List.of(121, 122, 123), 1);
            var events = list((Message) field(run, 7), 8);
            assertEquals(3, events.size());
            for (var event : events) {
                assertTrue(event.hasField(event.getDescriptorForType().findFieldByNumber(10)));
                assertEquals(1, field(event, 4));
                assertEquals(1, list(event, 12).size());
                assertTrue((int) field(list(event, 12).get(0), 4) > 0);
            }
            request(23928);
            assertEquals(run, field(last(1892, "OAOCHBHBPAP"), 14));
        }
        request(24024, 1, 1);
        assertEquals(0, field(last(4990, "EOCOOGHGBLI"), 1));
        assertEventPage(notifiedRun(), List.of(124, 125, 121), 0);
        request(21134);
        assertEquals(0, field(last(2904, "OJKPPCAKMHO"), 4));
        assertSelectedFight(notifiedRun(), 0, 124);
        assertEquals(48001, player.getSceneId());
        assertEquals(0, player.saves);
        assertEquals(4, player.getAvatars().getAvatarCount());
        assertTrue(player.getInventory().getItems().isEmpty());
    }

    private static void assertIdleRun(Message envelope) {
        assertTrue(envelope.hasField(envelope.getDescriptorForType().findFieldByNumber(14)));
        var run = (Message) field(envelope, 14);
        assertEquals(0, ((Descriptors.EnumValueDescriptor) field(run, 8)).getNumber());
        assertEquals(-1, field((Message) field(run, 7), 7));
        assertTrue(list((Message) field(run, 7), 8).isEmpty());
        assertTrue(list(run, 2).isEmpty());
    }

    @Test
    void legacyLoginAndBookClearStaleContinueStateWithoutAFormerLineup() throws Exception {
        ActivityEntryMessages48.sendSchedule(player);
        assertEquals(
                List.of(8638, 859, 5954), player.packets.stream().map(BasePacket::getOpcode).toList());
        assertIdleRun(last(5954, "LHJPFGEMAJL"));
        RoleCombatRoom48.enter(player);
        var book =
                (EntityGadget)
                        room.fixtures.values().stream()
                                .filter(e -> ((EntityGadget) e).getGadgetId() == 70350506)
                                .findFirst()
                                .orElseThrow();
        player.getPosition().set(book.getPosition());
        player.packets.clear();
        book.onInteract(player, GadgetInteractReq.newBuilder().setGadgetId(70350506).build());
        assertIdleRun(last(5954, "LHJPFGEMAJL"));
        request(23928);
        assertIdleRun(last(1892, "OAOCHBHBPAP"));
        assertEquals(0, player.saves);
    }

    private void reconnectWith(RoleCombatSession48.SavedRun saved, List<Integer> owned) {
        player = new Tester();
        player.setUid(1234);
        player.setWorld(room.world);
        room.addPlayer(player);
        player.getPlayerProgress().setRoleCombatRun(saved);
        session.player = player;
        addOwned(owned);
    }

    @Test
    void savedRunRestoresTheCurrentOfferWithFreshGuidsAndRetainsConfirmedChoice() throws Exception {
        addOwned(HARD);
        raw(25653, startPayload(7, OPENING, HARD));
        request(24024, 1, 1);
        var before = notifiedRun();
        assertEventPage(before, List.of(124, 125, 121), 0);
        // Exercise the same BSON codec as normal logout, with no live database.
        try (var client =
                com.mongodb.client.MongoClients.create(
                        "mongodb://127.0.0.1:1/?serverSelectionTimeoutMS=100&connectTimeoutMS=100")) {
            var mapper =
                    dev.morphia.Morphia.createDatastore(
                                    client,
                                    "theatre_reconnect_test",
                                    dev.morphia.mapping.MapperOptions.builder()
                                            .storeEmpties(true)
                                            .storeNulls(false)
                                            .build())
                            .getMapper();
            mapper.map(PlayerProgress.class, RoleCombatSession48.SavedRun.class);
            var document = mapper.toDocument(player.getPlayerProgress());
            var saved = document.get("roleCombatRun", org.bson.Document.class);
            assertEquals(OPENING, saved.get("opening"));
            assertEquals(HARD, saved.get("backup"));
            assertFalse(saved.toJson().toLowerCase(Locale.ROOT).contains("guid"));
            reconnectWith(mapper.fromDocument(PlayerProgress.class, document).getRoleCombatRun(), HARD);
            // Move the allocator forward so reusing any prior login's IDs cannot pass.
            player.getNextGameGuid();
            ActivityEntryMessages48.sendSchedule(player);
            assertEquals(
                    List.of(26658, 8638, 859, 920, 5954),
                    player.packets.stream().map(BasePacket::getOpcode).toList());
            var previews = list(decode(player.packets.get(0), 26658, "KJHPIPHNCHO"), 4);
            var run = (Message) field(last(5954, "LHJPFGEMAJL"), 14);
            assertEventPage(run, List.of(124, 125, 121), 0);
            assertTrialMirrors(run, previews, OPENING);
            assertNotEquals(list(before, 2), list(run, 2));
            request(21134, 12, 1);
            assertSelectedFight(notifiedRun(), 1, 125);
            var confirmed = mapper.toDocument(player.getPlayerProgress());
            reconnectWith(mapper.fromDocument(PlayerProgress.class, confirmed).getRoleCombatRun(), HARD);
            request(23928);
            // v122-v124 saved the selection even after leaving the stage. A query can precede login sync.
            var returned = (Message) field(last(1892, "OAOCHBHBPAP"), 14);
            assertEventPage(returned, List.of(124, 125, 121), 0);
            assertTrialMirrors(
                    returned, list(decode(player.packets.get(0), 26658, "KJHPIPHNCHO"), 4), OPENING);
            request(24024, 1, 1);
            assertEquals(1619, field(last(4990, "EOCOOGHGBLI"), 1));
            assertTrue(player.getInventory().getItems().isEmpty());
            assertEquals(12, player.getAvatars().getAvatarCount());
            assertEquals(0, player.saves);
        }
    }

    @Test
    void expiredOrUnusableLineupCannotAdvertiseContinue() throws Exception {
        addOwned(HARD);
        raw(25653, startPayload(7, OPENING, HARD));
        var saved = player.getPlayerProgress().getRoleCombatRun();
        reconnectWith(saved, HARD.subList(1, HARD.size()));
        ActivityEntryMessages48.sendSchedule(player);
        assertIdleRun(last(5954, "LHJPFGEMAJL"));
        var stale = JSON.toJsonTree(saved).getAsJsonObject();
        stale.addProperty("period", "2000-01");
        reconnectWith(JSON.fromJson(stale, RoleCombatSession48.SavedRun.class), HARD);
        ActivityEntryMessages48.sendSchedule(player);
        assertEquals(
                List.of(8638, 859, 5954), player.packets.stream().map(BasePacket::getOpcode).toList());
        assertIdleRun(last(5954, "LHJPFGEMAJL"));
        raw(25653, startPayload(7, OPENING, HARD));
        assertEquals(0, field(last(503, "PPILHCDBENO"), 3));
    }

    private Message notifiedRun() throws Exception {
        var packet =
                player.packets.stream().filter(p -> p.getOpcode() == 5954).findFirst().orElseThrow();
        return (Message) field(decode(packet, 5954, "LHJPFGEMAJL"), 14);
    }

    private static void assertEventPage(Message run, List<Integer> levels, int refreshes) {
        var info = (Message) field(run, 7);
        assertEquals(
                -1, field(info, 7), "An omitted int32 is the first choice, not an unselected page");
        assertEquals(2, ((Descriptors.EnumValueDescriptor) field(run, 8)).getNumber());
        assertEquals(0, field(run, 6));
        assertEquals(refreshes, field(info, 5));
        assertTrue(list(info, 3).isEmpty());
        assertEquals(levels, list(info, 8).stream().map(e -> field(list(e, 12).get(0), 4)).toList());
        for (var event : list(info, 8)) {
            assertEquals(80, field((Message) field(event, 10), 14), "Opening encounter flowers");
            assertEquals(0, field(event, 6), "An opening fight costs no flowers");
        }
        assertEquals(100, field(run, 1), "Previewing a reward must not grant it");
    }

    private static void assertSelectedFight(Message run, int index, int level) {
        var info = (Message) field(run, 7);
        assertEquals(3, ((Descriptors.EnumValueDescriptor) field(run, 8)).getNumber());
        assertEquals(index, field(info, 7));
        assertEquals(level, field(run, 6));
        assertEquals(0, field(info, 5));
        assertEquals(list(list(info, 8).get(index), 12), list(info, 3));
        assertEquals(100, field(run, 1));
    }

    @Test
    void choiceIsLockedInsideStageAndExitRepublishesTheSameOfferBeforeReopen() throws Exception {
        addBackup();
        var start = startPayload(5, TRIALS, BACKUP);
        raw(25653, start);
        request(21134, 12, 2);
        assertEquals(0, field(last(2904, "OJKPPCAKMHO"), 4));
        var order = new ArrayList<Integer>();
        for (var p : player.packets) order.add(Protocol48.outbound(p).getOpcode());
        assertEquals(List.of(4684, 5954, 2904), order);
        var selected = notifiedRun();
        assertSelectedFight(selected, 2, 123);
        request(21134, 12, 2);
        assertEquals(0, field(last(2904, "OJKPPCAKMHO"), 4));
        assertEquals(selected, notifiedRun());
        request(21134, 12, 1);
        assertNotEquals(0, field(last(2904, "OJKPPCAKMHO"), 4));
        assertEquals(1, room.world.transfers);
        assertEquals(48001, player.getSceneId());
        player.packets.clear();
        quitStage();
        assertEquals(48000, player.getSceneId());
        assertEquals(156, player.getScene().getDungeonManager().getDungeonData().getId());
        assertEquals(1004, player.getScene().getPrevScene());
        assertEquals(2, player.getScene().getPrevScenePoint());
        var returned = notifiedRun();
        assertEventPage(returned, List.of(121, 122, 123), 1);
        assertEquals(list(selected, 2), list(returned, 2));
        assertEquals(list(selected, 11), list(returned, 11));
        request(24024);
        assertEquals(returned, notifiedRun());
        raw(25653, start);
        assertEquals(returned, notifiedRun());
        request(23928);
        assertEquals(returned, field(last(1892, "OAOCHBHBPAP"), 14));
        assertEquals(48000, player.getSceneId());
        assertEquals(0, player.saves);
    }

    private void quitStage() throws Exception {
        var system =
                (emu.grasscutter.game.dungeons.DungeonSystem)
                        memory.allocateInstance(emu.grasscutter.game.dungeons.DungeonSystem.class);
        system.exitDungeon(player);
    }

    @Test
    void secondCardEntersStageOnceAndSpawnsInteractiveTeamEditor() throws Exception {
        addOwned(NORMAL);
        raw(25653, startPayload(6, OPENING, NORMAL));
        request(21134, 12, 1);
        assertEquals(48002, player.getSceneId());
        var stage = (Room) player.getScene();
        assertEquals(48000, stage.getPrevScene());
        assertEquals(150, stage.getDungeonManager().getDungeonData().getId());
        var notice = decode(player.packets.get(0), 4684, "PlayerEnterSceneNotify");
        assertEquals(48002, field(notice, 4));
        assertEquals(150, field(notice, 5));
        assertTrue(
                player.getPosition().equal3d(GameData.getDungeonDataMap().get(150).getStartPosition()));
        assertSelectedFight(notifiedRun(), 1, 122);
        int token = player.getEnterSceneToken();
        for (int n = 0; n < 4; n++) {
            request(21134, 12, 1);
            assertEquals(0, field(last(2904, "OJKPPCAKMHO"), 4));
            assertEquals(token, player.getEnterSceneToken());
        }
        assertEquals(1, room.world.transfers);
        player.setSceneLoadState(Player.SceneLoadState.LOADED);
        RoleCombatRoom48.enter(player);
        RoleCombatRoom48.enter(player);
        assertEquals(2, stage.fixtures.size());
        assertEquals(1, stage.sent.size());
        var appear = decode(stage.sent.get(0), 21014, "LHNIPONJCPF");
        var props = list(appear, 8).stream().map(m -> (Message) field(m, 13)).toList();
        assertEquals(2, props.size());
        for (var prop : props) {
            boolean key = field(prop, 1).equals(70350513);
            assertEquals(key ? 70350513 : 70350507, field(prop, 1));
            assertEquals(key ? 1001 : 1028, field(prop, 3));
            assertEquals(248002001, field(prop, 2));
            assertEquals(!key, field(prop, 10));
        }
        var editor =
                (EntityGadget)
                        stage.fixtures.values().stream()
                                .filter(e -> e.getConfigId() == 1028)
                                .findFirst()
                                .orElseThrow();
        var key =
                (EntityGadget)
                        stage.fixtures.values().stream()
                                .filter(e -> e.getConfigId() == 1001)
                                .findFirst()
                                .orElseThrow();
        assertEquals(70350513, key.getGadgetId());
        assertTrue(key.getPosition().equal3d(new Position(0.004f, 57.358002f, 0.044f)));
        assertTrue(editor.getPosition().equal3d(key.getPosition()));
        assertTrue(player.getPosition().computeDistance(editor.getPosition()) > 18);
        player.getPosition().set(editor.getPosition());
        player.packets.clear();
        editor.onInteract(player, GadgetInteractReq.newBuilder().setGadgetId(70350507).build());
        var response = GadgetInteractRsp.parseFrom(player.packets.get(0).getData());
        assertEquals(0, response.getRetcode());
        assertEquals(15, response.getInteractTypeValue());
        assertEquals(editor.getId(), response.getGadgetEntityId());
        player.getPosition().addZ(50);
        player.packets.clear();
        editor.onInteract(player, GadgetInteractReq.getDefaultInstance());
        assertNotEquals(0, GadgetInteractRsp.parseFrom(player.packets.get(0).getData()).getRetcode());
        assertEquals(2, stage.fixtures.size());
        assertEquals(0, player.saves);
    }

    private Room enterFight(int difficulty, boolean reroll, int index) throws Exception {
        var reserves = difficulty == 5 ? BACKUP : difficulty == 6 ? NORMAL : HARD;
        if (difficulty == 5) addBackup();
        else addOwned(reserves);
        raw(25653, startPayload(difficulty, TRIALS, reserves));
        if (reroll) request(24024, 1, 1);
        request(21134, 12, index);
        assertEquals(0, field(last(2904, "OJKPPCAKMHO"), 4));
        player.setSceneLoadState(Player.SceneLoadState.LOADED);
        RoleCombatRoom48.enter(player);
        player.getPosition().set(new Position(0, 56.7f, 0));
        return (Room) player.getScene();
    }

    private void submitTeam(List<Integer> ids) throws Exception {
        var type = schema.findMessageTypeByName("FJMNKFELOHC");
        var team = DynamicMessage.newBuilder(type);
        for (int id : ids) team.addRepeatedField(type.findFieldByNumber(1), id);
        raw(5243, team.build().toByteArray());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "5,false,0,74,4,24010101",
        "6,false,1,79,2,24030201",
        "7,false,2,84,4,22050201",
        "7,true,0,84,3,24066201",
        "6,true,1,79,9,26120101"
    })
    void teamAndGalleryRequestsStartOnePlayableFight(
            int difficulty, boolean reroll, int index, int monsterLevel, int count, int firstEnemy)
            throws Exception {
        var stage = enterFight(difficulty, reroll, index);
        var teams = player.getTeamManager();
        teams.getCurrentSinglePlayerTeamInfo().getAvatars().addAll(List.of(10000093, 10000063));
        var original = teams.getCurrentTeamInfo();
        var lineup = List.of(10000039, 10000089, 10000002, 10000014);
        var run = ActivityEntryMessages48.currentRun(player);
        submitTeam(lineup);
        assertEquals(0, field(last(27291, "BDHAGNAAPEE"), 5));
        var update = decode(player.packets.get(0), 29164, "SceneTeamUpdateNotify");
        assertEquals(lineup, teams.getCurrentTeamInfo().getAvatars());
        assertEquals(4, list(update, 8).size());
        for (int i = 0; i < 4; i++) {
            int avatarId = lineup.get(i);
            var member =
                    run.opening().stream().filter(m -> m.avatarId() == avatarId).findFirst().orElseThrow();
            assertEquals(member.guid(), field(list(update, 8).get(i), 12));
            var avatar = teams.getActiveTeam().get(i).getAvatar();
            assertEquals(member.guid(), avatar.getGuid());
            assertEquals(avatar.getWeapon().getGuid(), field(list(update, 8).get(i), 8));
            assertEquals(3, avatar.getAvatarType());
            assertNull(player.getAvatars().getAvatarById(avatarId));
        }
        assertEquals(
                1, stage.fixtures.values().stream().filter(EntityAvatar.class::isInstance).count());
        var ids = List.copyOf(teams.getActiveTeam());
        submitTeam(lineup);
        assertEquals(1, player.packets.size());
        assertEquals(ids, teams.getActiveTeam());
        request(23525);
        assertEquals(0, field(last(27938, "GHEGIIDIPOP"), 9));
        assertEquals(
                72001 + difficulty - 5,
                field(decode(player.packets.get(0), 29611, "GalleryStartNotify"), 14));
        var challenge = stage.getChallenge();
        assertTrue(challenge.inProgress());
        assertEquals(count, challenge.getGoal());
        var begin =
                stage.sent.stream()
                        .filter(PacketDungeonChallengeBeginNotify.class::isInstance)
                        .findFirst()
                        .orElseThrow();
        assertEquals(
                248001001 + (difficulty - 5) * 1000,
                field(decode(begin, 22229, "DungeonChallengeBeginNotify"), 15));
        var spawn = decode(stage.sent.get(stage.sent.size() - 1), 21014, "LHNIPONJCPF");
        assertEquals(count, list(spawn, 8).size());
        var monsters =
                stage.fixtures.values().stream()
                        .filter(EntityMonster.class::isInstance)
                        .map(EntityMonster.class::cast)
                        .toList();
        assertEquals(count, monsters.size());
        assertTrue(monsters.stream().anyMatch(m -> m.getEntityTypeId() == firstEnemy));
        assertTrue(monsters.stream().allMatch(m -> m.isAlive() && m.getLevel() == monsterLevel));
        assertTrue(stage.fixtures.values().stream().noneMatch(EntityGadget.class::isInstance));
        var before = Map.copyOf(stage.fixtures);
        RoleCombatRoom48.enter(player);
        request(23525);
        assertEquals(0, field(last(27938, "GHEGIIDIPOP"), 9));
        assertEquals(1, player.packets.size());
        assertSame(challenge, stage.getChallenge());
        submitTeam(AVATARS.subList(1, 5));
        assertNotEquals(0, field(last(27291, "BDHAGNAAPEE"), 5));
        assertEquals(before, stage.fixtures);
        challenge.onMonsterDeath(monsters.get(0));
        challenge.onMonsterDeath(monsters.get(0));
        assertEquals(1, challenge.getScore().get());
        assertEquals(List.of(10000093, 10000063), original.getAvatars());
        room.world.reject = true;
        assertFalse(RoleCombatRoom48.enterRestRoom(player));
        assertTrue(challenge.inProgress());
        assertEquals(lineup, teams.getCurrentTeamInfo().getAvatars());
        room.world.reject = false;
        assertTrue(RoleCombatRoom48.enterRestRoom(player));
        assertFalse(challenge.inProgress());
        assertSame(original, teams.getCurrentTeamInfo());
        assertTrue(teams.getActiveTeam().isEmpty());
        assertEquals(0, player.saves);
        assertTrue(player.getInventory().getItems().isEmpty());
    }

    @Test
    void mixedTeamCanSwitchWithoutChangingSavedSelectionAndFinishesOnlyOnce() throws Exception {
        addOwned(List.of(10000089, 10000014));
        addBackup();
        var owned = player.getAvatars().getAvatarById(10000089);
        var weapon = new emu.grasscutter.game.inventory.GameItem(11401);
        weapon.setOwner(player);
        owned.getEquips().put(weapon.getEquipSlot(), weapon);
        var opening = new ArrayList<>(TRIALS);
        opening.set(0, owned.getAvatarId());
        raw(25653, startPayload(5, opening, BACKUP));
        request(21134);
        var stage = (Room) player.getScene();
        player.setSceneLoadState(Player.SceneLoadState.LOADED);
        RoleCombatRoom48.enter(player);
        var teams = player.getTeamManager();
        var original = teams.getCurrentTeamInfo();
        original.getAvatars().addAll(List.of(10000014, 10000089));
        teams.setCurrentCharacterIndex(1);
        var first = new EntityAvatar(stage, player.getAvatars().getAvatarById(10000014));
        var second = new EntityAvatar(stage, owned);
        teams.getActiveTeam().addAll(List.of(first, second));
        stage.addEntity(second);
        var lineup = List.of(10000014, 10000002, 10000039, 10000089);
        submitTeam(lineup);
        assertEquals(0, field(last(27291, "BDHAGNAAPEE"), 5));
        assertSame(second, teams.getActiveTeam().get(3));
        assertNotSame(first.getAvatar(), teams.getCurrentAvatarEntity().getAvatar());
        assertEquals(3, teams.getCurrentAvatarEntity().getAvatar().getAvatarType());
        assertEquals(0, teams.getCurrentCharacterIndex());
        assertSame(original, teams.getCurrentSinglePlayerTeamInfo());
        assertFalse(stage.fixtures.containsKey(second.getId()));
        request(23525);
        assertEquals(0, field(last(27938, "GHEGIIDIPOP"), 9));
        teams.changeAvatar(owned.getGuid());
        assertSame(second, teams.getCurrentAvatarEntity());
        assertTrue(stage.fixtures.containsKey(second.getId()));
        var battle = stage.getChallenge();
        var enemies =
                stage.fixtures.values().stream()
                        .filter(EntityMonster.class::isInstance)
                        .map(EntityMonster.class::cast)
                        .toList();
        // Exercise the challenge lifecycle without the normal dungeon's account watchers.
        stage.setDungeonManager(null);
        player.packets.clear();
        enemies.forEach(battle::onMonsterDeath);
        assertTrue(battle.isSuccess());
        assertFalse(battle.inProgress());
        assertEquals(
                1,
                stage.sent.stream().filter(PacketDungeonChallengeFinishNotify.class::isInstance).count());
        assertEquals(72001, field(findPacket(988, "MLHPNJCMLFA"), 15));
        assertSettlement(stage, true, battle.getFinishedTime());
        battle.onMonsterDeath(enemies.get(0));
        assertEquals(enemies.size(), battle.getScore().get());
        assertEquals(1, player.packets.stream().filter(p -> p.getOpcode() == 1764).count());
        assertTrue(RoleCombatRoom48.enterRestRoom(player));
        assertSame(original, teams.getCurrentTeamInfo());
        assertEquals(1, teams.getCurrentCharacterIndex());
        assertEquals(List.of(10000014, 10000089), original.getAvatars());
        assertTrue(teams.getTeamResonances().isEmpty());
        assertSame(first.getAvatar(), player.getAvatars().getAvatarById(10000014));
        assertEquals(1, player.saves);
    }

    private void assertSettlement(Room stage, boolean success, int elapsed) throws Exception {
        var envelope = last(1764, "EAMKOKICMOO");
        assertTrue(envelope.getUnknownFields().asMap().isEmpty());
        var detail = envelope.getDescriptorForType().findFieldByNumber(1864);
        assertEquals(detail, envelope.getOneofFieldDescriptor(detail.getContainingOneof()));
        assertEquals(RoleCombatRoom48.dungeonId(stage.id), field(envelope, 3));
        assertEquals(success, field(envelope, 10));
        assertEquals(success ? 1 : 0, field(envelope, 5));
        assertEquals(elapsed, field(envelope, 2));
        assertTrue((int) field(envelope, 6) > Instant.now().getEpochSecond());
        var result = (Message) field(envelope, 1864);
        assertTrue(result.getUnknownFields().asMap().isEmpty());
        assertEquals(false, field(result, 1));
        assertEquals(false, field(result, 11));
        assertEquals(success ? 80 : 0, field(result, 7));
        assertEquals(elapsed, field(result, 13));
        var expected =
                player.getTeamManager().getActiveTeam().stream().map(e -> e.getAvatar().getGuid()).toList();
        assertEquals(4, expected.size());
        assertEquals(expected, field(result, 2));
        assertEquals(0, ((Descriptors.EnumValueDescriptor) field(result, 6)).getNumber());
        if (success) {
            var run = notifiedRun();
            assertEquals(1, ((Descriptors.EnumValueDescriptor) field(run, 8)).getNumber());
            var candidates =
                    ActivityEntryMessages48.currentRun(player).backup().stream()
                            .limit(2)
                            .map(RoleCombatSession48.Member::guid)
                            .toList();
            assertEquals(candidates, field(result, 9));
            assertEquals(candidates, field(run, 5));
            for (var member : list(run, 2)) {
                assertEquals(expected.contains(field(member, 13)) ? 1 : 0, field(member, 3));
            }
            assertEquals(
                    List.of(988, 5954, 1764),
                    player.packets.stream()
                            .map(BasePacket::getOpcode)
                            .filter(id -> id == 988 || id == 5954 || id == 1764)
                            .toList());
        } else {
            assertEquals(List.of(), field(result, 9));
            assertFalse(ActivityEntryMessages48.currentRun(player).won());
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"5,0,5270", "6,1,20780", "7,2,5270"})
    void settleOnceAndReenterSameCardWithFreshTeam(int difficulty, int index, int cmd)
            throws Exception {
        var stage = enterFight(difficulty, true, index);
        var saved = player.getPlayerProgress().getRoleCombatRun();
        var run = ActivityEntryMessages48.currentRun(player);
        submitTeam(AVATARS.subList(0, 4));
        request(23525);
        var old = stage.getChallenge();
        var dungeon = stage.getDungeonManager();
        stage.setDungeonManager(null);
        player.packets.clear();
        var mobs =
                stage.fixtures.values().stream()
                        .filter(EntityMonster.class::isInstance)
                        .map(EntityMonster.class::cast)
                        .toList();
        old.setStartedAt(stage.getSceneTimeSeconds() - 21);
        mobs.forEach(old::onMonsterDeath);
        stage.setDungeonManager(dungeon);
        assertTrue(old.isSuccess());
        assertTrue(old.getFinishedTime() >= 21);
        assertSettlement(stage, true, old.getFinishedTime());
        assertFalse(stage.fixtures.values().stream().anyMatch(EntityMonster.class::isInstance));
        old.done();
        assertEquals(1, player.packets.stream().filter(p -> p.getOpcode() == 1764).count());
        request(cmd);
        assertEquals(2, room.world.transfers);
        assertSame(stage, player.getScene());
        assertEquals(
                JSON.toJsonTree(saved), JSON.toJsonTree(player.getPlayerProgress().getRoleCombatRun()));
        assertEquals(run, ActivityEntryMessages48.currentRun(player));
        assertSelectedFight(notifiedRun(), index, run.levels().get(index));
        assertNotSame(dungeon, stage.getDungeonManager());
        assertFalse(stage.isDontDestroyWhenEmpty());
        assertNull(stage.getChallenge());
        assertNull(player.getTeamManager().getRoleCombatTeam());
        assertEquals(Player.SceneLoadState.LOADING, player.getSceneLoadState());
        assertTrue(player.packets.stream().noneMatch(p -> p.getOpcode() == 1764));
        var enter =
                player.packets.stream()
                        .filter(p -> p instanceof PacketPlayerEnterSceneNotify)
                        .findFirst()
                        .orElseThrow();
        var transfer = decode(enter, 4684, "PlayerEnterSceneNotify");
        assertEquals(stage.id, field(transfer, 4));
        assertEquals(149 + difficulty - 5, field(transfer, 5));
        router.handle(session, cmd, new byte[0], new byte[0]);
        assertEquals(2, room.world.transfers);
        player.setSceneLoadState(Player.SceneLoadState.LOADED);
        RoleCombatRoom48.enter(player);
        RoleCombatRoom48.enter(player);
        assertEquals(
                2, stage.fixtures.values().stream().filter(EntityGadget.class::isInstance).count());
        submitTeam(AVATARS.subList(1, 5));
        assertEquals(0, field(last(27291, "BDHAGNAAPEE"), 5));
        request(23525);
        assertEquals(0, field(last(27938, "GHEGIIDIPOP"), 9));
        assertEquals(0, stage.getChallenge().getScore().get());
        assertEquals(
                old.getGoal(),
                stage.fixtures.values().stream().filter(EntityMonster.class::isInstance).count());
    }

    @Test
    void restartDuringBattleIsAtomicAndNeverSettlesTheAbortedAttempt() throws Exception {
        router.handle(session, 5270, new byte[0], new byte[0]);
        assertEquals(0, room.world.transfers);
        var stage = enterFight(5, false, 1);
        submitTeam(AVATARS.subList(0, 4));
        request(23525);
        var battle = stage.getChallenge();
        var before = Map.copyOf(stage.fixtures);
        var team = player.getTeamManager().getRoleCombatTeam();
        var actor = player.getTeamManager().getCurrentAvatarEntity().getAvatar();
        var prop = emu.grasscutter.game.props.FightProperty.FIGHT_PROP_CUR_HP;
        float startHp = actor.getFightProperty(prop);
        actor.setFightProperty(prop, 1);
        assertTrue(startHp > 1);
        router.handle(session, 5270, new byte[0], new byte[] {8, 1});
        router.handle(session, 20780, new byte[0], new byte[0]);
        assertEquals(1, room.world.transfers);
        room.world.reject = true;
        router.handle(session, 5270, new byte[0], new byte[0]);
        assertEquals(2, room.world.transfers);
        assertTrue(battle.inProgress());
        assertEquals(1f, actor.getFightProperty(prop));
        assertEquals(before, stage.fixtures);
        assertSame(team, player.getTeamManager().getRoleCombatTeam());
        room.world.reject = false;
        request(5270);
        assertFalse(battle.inProgress());
        assertNull(stage.getChallenge());
        assertEquals(startHp, actor.getFightProperty(prop));
        assertTrue(player.packets.stream().noneMatch(p -> p.getOpcode() == 1764));
        assertEquals(1, player.packets.stream().filter(p -> p.getOpcode() == 988).count());
        assertFalse(stage.fixtures.values().stream().anyMatch(EntityMonster.class::isInstance));
        assertSelectedFight(notifiedRun(), 1, 122);
        assertEquals(0, player.saves);
    }

    @Test
    void replayRestoresStoredEnergyWhenTheTeamIsRecreated() throws Exception {
        boolean energyUsage = GAME_OPTIONS.energyUsage;
        GAME_OPTIONS.energyUsage = true;
        try {
            var stage = enterFight(5, false, 0);
            submitTeam(AVATARS.subList(0, 4));
            var actor = player.getTeamManager().getCurrentAvatarEntity().getAvatar();
            var energy = actor.getSkillDepot().getElementType().getCurEnergyProp();
            actor.setCurrentEnergy(energy, 17f);
            request(23525);
            assertTrue(stage.getChallenge().inProgress());
            actor.setCurrentEnergy(energy, 3f);
            request(5270);
            assertEquals(17f, actor.getFightProperty(energy));
            player.setSceneLoadState(Player.SceneLoadState.LOADED);
            RoleCombatRoom48.enter(player);
            submitTeam(AVATARS.subList(0, 4));
            assertEquals(0, field(last(27291, "BDHAGNAAPEE"), 5));
            assertSame(actor, player.getTeamManager().getCurrentAvatarEntity().getAvatar());
            assertEquals(17f, actor.getFightProperty(energy));
        } finally {
            GAME_OPTIONS.energyUsage = energyUsage;
        }
    }

    private void winAct(Room stage, List<Integer> ids) throws Exception {
        submitTeam(ids);
        assertEquals(0, field(last(27291, "BDHAGNAAPEE"), 5));
        request(23525);
        assertEquals(0, field(last(27938, "GHEGIIDIPOP"), 9));
        var battle = stage.getChallenge();
        var dungeon = stage.getDungeonManager();
        stage.setDungeonManager(null);
        player.packets.clear();
        var monsters =
                stage.fixtures.values().stream()
                        .filter(EntityMonster.class::isInstance)
                        .map(EntityMonster.class::cast)
                        .toList();
        assertFalse(monsters.isEmpty());
        monsters.forEach(battle::onMonsterDeath);
        stage.setDungeonManager(dungeon);
        assertTrue(battle.isSuccess());
        assertTrue(ActivityEntryMessages48.currentRun(player).won());
    }

    private void equipReserves(List<Integer> ids) {
        for (var id : ids) {
            var avatar = player.getAvatars().getAvatarById(id);
            var weapon = new emu.grasscutter.game.inventory.GameItem(11401);
            weapon.setOwner(player);
            avatar.getEquips().put(weapon.getEquipSlot(), weapon);
        }
    }

    @Test
    void companionChoiceRequiresVictoryAndAcceptedReturnBeforeAdvancing() throws Exception {
        var stage = enterFight(7, true, 1);
        equipReserves(HARD);
        request(27994);
        assertNotEquals(0, field(last(21615, "GKFNJDOPABA"), 1));
        winAct(stage, AVATARS.subList(0, 4));
        var victory = ActivityEntryMessages48.currentRun(player);
        var recruit = victory.backup().get(1);
        for (byte[] invalid :
                List.of(
                        new byte[] {16, 2}, new byte[] {8, 1}, new byte[] {16}, new byte[] {16, 0, 16, 1})) {
            raw(27994, invalid);
            assertNotEquals(0, field(last(21615, "GKFNJDOPABA"), 1));
            assertSame(victory, ActivityEntryMessages48.currentRun(player));
        }
        for (int i = 0; i < 2; i++) {
            request(27994, 2, 1);
            var reply = last(21615, "GKFNJDOPABA");
            assertEquals(0, field(reply, 1));
            assertEquals(recruit.guid(), field(reply, 6));
        }
        request(27994);
        assertNotEquals(0, field(last(21615, "GKFNJDOPABA"), 1));
        room.world.reject = true;
        assertFalse(RoleCombatRoom48.enterRestRoom(player));
        assertEquals(1, ActivityEntryMessages48.currentRun(player).act());
        assertEquals(100, ActivityEntryMessages48.currentRun(player).flowers());
        room.world.reject = false;
        request(6994);
        var page = notifiedRun();
        assertEquals(2, field(page, 15));
        assertEquals(180, field(page, 1));
        assertEquals(2, ((Descriptors.EnumValueDescriptor) field(page, 8)).getNumber());
        assertEquals(-1, field((Message) field(page, 7), 7));
        assertEquals(1, field((Message) field(page, 7), 5));
        assertEquals(7, list(page, 2).size());
        assertEquals(recruit.guid(), field(list(page, 2).get(6), 13));
        assertEquals(
                List.of(1, 1, 1, 1, 0, 0, 0), list(page, 2).stream().map(m -> field(m, 3)).toList());
        assertEquals(11, list(page, 11).size());
        assertTrue(list(page, 11).stream().noneMatch(m -> field(m, 5).equals(recruit.avatarId())));
        assertTrue(RoleCombatRoom48.enterRestRoom(player));
        assertEquals(180, ActivityEntryMessages48.currentRun(player).flowers());
        request(27994);
        assertNotEquals(0, field(last(21615, "GKFNJDOPABA"), 1));
        request(23928);
        assertEquals(page, field(last(1892, "OAOCHBHBPAP"), 14));
        request(21134, 12, 1);
        assertEquals(128, field(notifiedRun(), 6));
        player.setSceneLoadState(Player.SceneLoadState.LOADED);
        RoleCombatRoom48.enter(player);
        submitTeam(List.of(HARD.get(0), AVATARS.get(0), AVATARS.get(1), AVATARS.get(2)));
        assertNotEquals(0, field(last(27291, "BDHAGNAAPEE"), 5));
        submitTeam(List.of(recruit.avatarId(), AVATARS.get(0), AVATARS.get(1), AVATARS.get(2)));
        assertEquals(0, field(last(27291, "BDHAGNAAPEE"), 5));
        request(23525);
        assertTrue(stage.getChallenge().inProgress());
        player.packets.clear();
        stage.getChallenge().fail();
        quitStage();
        assertEquals(2, ActivityEntryMessages48.currentRun(player).act());
        assertEquals(180, ActivityEntryMessages48.currentRun(player).flowers());
        assertEquals(0, ActivityEntryMessages48.currentRun(player).uses(recruit.avatarId()));
    }

    @Test
    void timeoutAfterWinUsesFirstOfferAndLegacySaveHasNoPhantomVictory() throws Exception {
        var stage = enterFight(6, true, 0);
        var legacy = JSON.toJsonTree(player.getPlayerProgress().getRoleCombatRun()).getAsJsonObject();
        for (var key : List.of("recruited", "appearances", "winningTeam", "pickedId"))
            legacy.remove(key);
        winAct(stage, AVATARS.subList(0, 4));
        quitStage();
        var next = ActivityEntryMessages48.currentRun(player);
        assertEquals(2, next.act());
        assertEquals(List.of(NORMAL.get(0)), next.recruited());
        assertEquals(180, next.flowers());
        reconnectWith(JSON.fromJson(legacy, RoleCombatSession48.SavedRun.class), NORMAL);
        request(23928);
        var page = (Message) field(last(1892, "OAOCHBHBPAP"), 14);
        assertEventPage(page, List.of(124, 125, 121), 0);
        assertEquals(1, field(page, 15));
    }

    @Test
    void savedVictoryRemapsGuidsAndConsumesExactlyOnceAfterReconnect() throws Exception {
        var stage = enterFight(7, false, 0);
        winAct(stage, AVATARS.subList(0, 4));
        request(27994, 2, 1);
        var saved = player.getPlayerProgress().getRoleCombatRun();
        var savedJson = JSON.toJsonTree(saved);
        assertFalse(savedJson.toString().toLowerCase(Locale.ROOT).contains("guid"));
        var old = player.getAvatars().getAvatarById(HARD.get(1)).getGuid();
        stage.setChallenge(null);
        // Force a different allocation order for the new login's owned GUIDs.
        var loginOrder = new ArrayList<>(HARD);
        Collections.reverse(loginOrder);
        reconnectWith(JSON.fromJson(savedJson, RoleCombatSession48.SavedRun.class), loginOrder);
        stage.addPlayer(player);
        ActivityEntryMessages48.sendSchedule(player);
        assertTrue(ActivityEntryMessages48.currentRun(player).won());
        player.setSceneLoadState(Player.SceneLoadState.LOADED);
        ActivityEntryMessages48.resumePendingStage(player);
        ActivityEntryMessages48.resumePendingStage(player);
        assertEquals(48000, player.getSceneId());
        var next = ActivityEntryMessages48.currentRun(player);
        assertEquals(2, next.act());
        assertEquals(180, next.flowers());
        assertEquals(List.of(HARD.get(1)), next.recruited());
        assertNotEquals(old, next.playable(HARD.get(1)).guid());
        assertEquals(
                player.getAvatars().getAvatarById(HARD.get(1)).getGuid(),
                next.playable(HARD.get(1)).guid());
        request(24024, 1, 1);
        reconnectWith(player.getPlayerProgress().getRoleCombatRun(), HARD);
        request(23928);
        var resumed = ActivityEntryMessages48.currentRun(player);
        assertEquals(2, resumed.act());
        assertEquals(List.of(130, 131, 127), resumed.levels());
        assertEquals(180, resumed.flowers());
        var brief = (Message) field(last(1892, "OAOCHBHBPAP"), 7);
        assertEquals(1, field(brief, 6));
        assertEquals(1, field(brief, 1366));
        assertEquals(1, resumed.uses(AVATARS.get(0)));
        assertEquals(next.recruited(), resumed.recruited());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"5,3", "6,6", "7,8"})
    void allActsAllowAFullTeamAndEndOnce(int difficulty, int count) throws Exception {
        var reserves = difficulty == 5 ? NORMAL.subList(0, 4) : difficulty == 6 ? NORMAL : HARD;
        addOwned(reserves);
        equipReserves(reserves);
        raw(25653, startPayload(difficulty, TRIALS, reserves));
        var levels = List.of(121, 128, 81, 133, 139, 79, 145, 47);
        int balance = 100;
        for (int act = 1; act <= count; act++) {
            var run = ActivityEntryMessages48.currentRun(player);
            assertEquals(act, run.act());
            assertEquals(balance, run.flowers());
            boolean boss = act == 3 || act == 6 || act == 8;
            assertEquals(!boss, run.canRefresh());
            if (boss) {
                request(24024, 1, 1);
                assertEquals(1619, field(last(4990, "EOCOOGHGBLI"), 1));
            }
            request(21134, 12, act == 2 ? 1 : 0);
            assertEquals(levels.get(act - 1), field(notifiedRun(), 6));
            player.setSceneLoadState(Player.SceneLoadState.LOADED);
            RoleCombatRoom48.enter(player);
            if (act == 3) {
                submitTeam(AVATARS.subList(0, 4));
                assertNotEquals(0, field(last(27291, "BDHAGNAAPEE"), 5));
            }
            var lineup =
                    run.cast().stream()
                            .map(RoleCombatSession48.Member::avatarId)
                            .filter(id -> run.uses(id) < 2)
                            .limit(4)
                            .toList();
            assertEquals(4, lineup.size());
            winAct((Room) player.getScene(), lineup);
            var detail = (Message) field(last(1764, "EAMKOKICMOO"), 1864);
            assertEquals(boss ? 125 : 80, field(detail, 7));
            balance += boss ? 125 : 80;
            assertEquals(act == count, field(detail, 1));
            if (act < count) {
                assertEquals(1, ((Descriptors.EnumValueDescriptor) field(notifiedRun(), 8)).getNumber());
                assertFalse(((List<?>) field(detail, 9)).isEmpty());
                request(27994);
                assertEquals(0, field(last(21615, "GKFNJDOPABA"), 1));
            } else {
                assertEquals(4, ((Descriptors.EnumValueDescriptor) field(notifiedRun(), 8)).getNumber());
                assertEquals(difficulty, field((Message) field(detail, 8), 3));
                assertEquals(List.of(), field(detail, 9));
            }
            request(6994);
            assertEquals(48000, player.getSceneId());
            var schedule = (Message) field(findPacket(8638, "CJBHKGPJMMO"), 10);
            assertEquals(act, field(schedule, 6));
            assertEquals(act, field(schedule, 1366));
            assertEquals(0, player.getPrimogems());
            if (act < count) {
                assertEquals(act + 1, field(notifiedRun(), 15));
                assertEquals(balance, field(notifiedRun(), 1));
            }
        }
        assertNull(ActivityEntryMessages48.currentRun(player));
        assertNull(player.getPlayerProgress().getRoleCombatRun());
        assertIdleRun(last(5954, "LHJPFGEMAJL"));
        raw(25653, startPayload(difficulty, TRIALS, reserves));
        assertEquals(1, ActivityEntryMessages48.currentRun(player).act());
    }

    @Test
    void failedFightCanRetryWithoutWinningFlowers() throws Exception {
        var stage = enterFight(6, false, 1);
        submitTeam(AVATARS.subList(0, 4));
        request(23525);
        var battle = stage.getChallenge();
        player.packets.clear();
        battle.fail();
        assertSettlement(stage, false, battle.getFinishedTime());
        request(20780);
        assertSelectedFight(notifiedRun(), 1, 122);
        assertNull(player.getTeamManager().getRoleCombatTeam());
        assertEquals(2, room.world.transfers);
    }

    @Test
    void rejectIncompleteOrIneligibleTeamAndStartBeforeChange() throws Exception {
        request(23525);
        assertNotEquals(0, field(last(27938, "GHEGIIDIPOP"), 9));
        var stage = enterFight(5, false, 0);
        request(23525);
        assertNotEquals(0, field(last(27938, "GHEGIIDIPOP"), 9));
        for (var ids :
                List.of(
                        AVATARS.subList(1, 4),
                        AVATARS.subList(0, 5),
                        List.of(10000089, 10000089, 10000014, 10000002),
                        List.of(10000089, 10000014, 10000002, BACKUP.get(0)),
                        TRIALS.subList(0, 4))) {
            submitTeam(ids);
            assertNotEquals(0, field(last(27291, "BDHAGNAAPEE"), 5));
        }
        raw(5243, new byte[] {10, 12, 1});
        assertNotEquals(0, field(last(27291, "BDHAGNAAPEE"), 5));
        assertNull(stage.getChallenge());
        assertNull(player.getTeamManager().getRoleCombatTeam());
        assertEquals(2, stage.fixtures.size());
        request(5243, 1, 10000089, 1, 10000014, 1, 10000002, 1, 10000039);
        assertEquals(0, field(last(27291, "BDHAGNAAPEE"), 5));
        var removed = GameData.getMonsterDataMap().remove(24010101);
        try {
            request(23525);
            assertNotEquals(0, field(last(27938, "GHEGIIDIPOP"), 9));
            assertNull(stage.getChallenge());
            assertEquals(
                    2, stage.fixtures.values().stream().filter(EntityGadget.class::isInstance).count());
        } finally {
            GameData.getMonsterDataMap().put(24010101, removed);
        }
        request(23525);
        assertEquals(0, field(last(27938, "GHEGIIDIPOP"), 9));
        stage.getChallenge().fail();
        assertNull(stage.getChallenge());
        assertEquals(
                2, stage.fixtures.values().stream().filter(EntityGadget.class::isInstance).count());
    }

    @Test
    void rejectedTransferAndMissingStageResourcesLeaveCardsRetryable() throws Exception {
        addBackup();
        raw(25653, startPayload(5, TRIALS, BACKUP));
        var before = player.getPlayerProgress().getRoleCombatRun();
        var data = (RoleCombatEntryProtocolTest.TestDungeon) GameData.getDungeonDataMap().get(149);
        data.missing = true;
        try {
            request(21134);
            assertNotEquals(0, field(last(2904, "OJKPPCAKMHO"), 4));
            assertEquals(0, room.world.transfers);
        } finally {
            data.missing = false;
        }
        var editor = GameData.getGadgetDataMap().remove(70350507);
        try {
            request(21134);
            assertNotEquals(0, field(last(2904, "OJKPPCAKMHO"), 4));
            assertEquals(0, room.world.transfers);
        } finally {
            GameData.getGadgetDataMap().put(70350507, editor);
        }
        room.world.reject = true;
        request(21134);
        assertNotEquals(0, field(last(2904, "OJKPPCAKMHO"), 4));
        assertEquals(48000, player.getSceneId());
        assertSame(before, player.getPlayerProgress().getRoleCombatRun());
        request(23928);
        assertEventPage((Message) field(last(1892, "OAOCHBHBPAP"), 14), List.of(121, 122, 123), 1);
        room.world.reject = false;
        request(21134, 12, 2);
        assertEquals(48001, player.getSceneId());
        assertSelectedFight(notifiedRun(), 2, 123);
    }

    @Test
    void legacyConfirmedCardResumesOnlyOnceAfterTheRoomHandshake() throws Exception {
        addOwned(NORMAL);
        raw(25653, startPayload(6, OPENING, NORMAL));
        var legacy = JSON.toJsonTree(player.getPlayerProgress().getRoleCombatRun()).getAsJsonObject();
        legacy.addProperty("selectedIndex", 1);
        legacy.remove("enteredStage");
        reconnectWith(JSON.fromJson(legacy, RoleCombatSession48.SavedRun.class), NORMAL);
        ActivityEntryMessages48.sendSchedule(player);
        assertEquals(48000, player.getSceneId());
        assertEquals(0, room.world.transfers);
        player.packets.clear();
        ActivityEntryMessages48.resumePendingStage(player);
        ActivityEntryMessages48.resumePendingStage(player);
        assertEquals(1, room.world.transfers);
        assertEquals(48002, player.getSceneId());
        assertSelectedFight(notifiedRun(), 1, 122);
        quitStage();
        ActivityEntryMessages48.resumePendingStage(player);
        assertEquals(48000, player.getSceneId());
        var saved = player.getPlayerProgress().getRoleCombatRun();
        reconnectWith(saved, NORMAL);
        ActivityEntryMessages48.sendSchedule(player);
        ActivityEntryMessages48.resumePendingStage(player);
        assertEquals(48000, player.getSceneId());
        assertEquals(2, room.world.transfers);
    }

    @Test
    void savedSecondCardCanReenterFromRestRoomAndReconnectInsideStage() throws Exception {
        addOwned(HARD);
        raw(25653, startPayload(7, OPENING, HARD));
        request(21134, 12, 1);
        var saved = player.getPlayerProgress().getRoleCombatRun();
        reconnectWith(saved, HARD);
        ActivityEntryMessages48.sendSchedule(player);
        assertEquals(48000, player.getSceneId());
        request(21134, 12, 1);
        assertEquals(48003, player.getSceneId());
        assertSelectedFight(notifiedRun(), 1, 122);
        var stage = (Room) player.getScene();
        stage.setDungeonManager(null);
        reconnectWith(saved, HARD);
        stage.addPlayer(player);
        ActivityEntryMessages48.sendSchedule(player);
        var login = decode(new PacketPlayerEnterSceneNotify(player), 4684, "PlayerEnterSceneNotify");
        assertEquals(151, field(login, 5));
        RoleCombatRoom48.enter(player);
        assertEquals(151, stage.getDungeonManager().getDungeonData().getId());
        assertEquals(2, stage.fixtures.size());
        quitStage();
        assertEquals(48000, player.getSceneId());
    }

    @Test
    void refreshPreservesUnselectedIndexAndUsesTheNewOffer() throws Exception {
        addBackup();
        raw(25653, startPayload(5, TRIALS, BACKUP));
        request(24024);
        assertEventPage(notifiedRun(), List.of(121, 122, 123), 1);
        request(24024, 1, 1);
        assertEquals(0, field(last(4990, "EOCOOGHGBLI"), 1));
        var refreshed = notifiedRun();
        assertEventPage(refreshed, List.of(124, 125, 121), 0);
        request(24024, 1, 1);
        assertEquals(1619, field(last(4990, "EOCOOGHGBLI"), 1));
        request(23928);
        assertEquals(refreshed, field(last(1892, "OAOCHBHBPAP"), 14));
        request(21134, 12, 1);
        assertEquals(0, field(last(2904, "OJKPPCAKMHO"), 4));
        assertSelectedFight(notifiedRun(), 1, 125);
    }

    @Test
    void invalidEventRequestsCannotSelectTheFirstCardOrChangeTheOffer() throws Exception {
        request(21134);
        assertNotEquals(0, field(last(2904, "OJKPPCAKMHO"), 4));
        addBackup();
        raw(25653, startPayload(5, TRIALS, BACKUP));
        for (var payload :
                List.of(
                        new byte[] {0x60, 3},
                        new byte[] {0x60},
                        new byte[] {0x62, 0},
                        new byte[] {0x60, 0, 0x60, 1},
                        new byte[] {8, 1})) {
            raw(21134, payload);
            assertEquals(1, player.packets.size());
            assertNotEquals(0, field(last(2904, "OJKPPCAKMHO"), 4));
        }
        player.setSceneId(3);
        request(21134);
        assertNotEquals(0, field(last(2904, "OJKPPCAKMHO"), 4));
        player.setSceneId(48000);
        request(23928);
        assertEventPage((Message) field(last(1892, "OAOCHBHBPAP"), 14), List.of(121, 122, 123), 1);
        raw(21134, new byte[] {0x60, 0});
        assertEquals(0, field(last(2904, "OJKPPCAKMHO"), 4));
        assertSelectedFight(notifiedRun(), 0, 121);
    }

    @Test
    void invalidStartDoesNotCreateOrOverwriteAChallenge() throws Exception {
        request(20463);
        for (var data :
                List.of(
                        new byte[0],
                        new byte[] {0x6a, 4, 1},
                        startPayload(1, TRIALS, BACKUP),
                        startPayload(5, TRIALS, BACKUP),
                        startPayload(5, TRIALS, List.of()))) {
            raw(25653, data);
            assertEquals(1, player.packets.size());
            assertNotEquals(0, field(last(503, "PPILHCDBENO"), 3));
        }
        request(23928);
        assertIdleRun(last(1892, "OAOCHBHBPAP"));
        addBackup();
        raw(25653, startPayload(5, TRIALS, BACKUP));
        assertEquals(0, field(last(503, "PPILHCDBENO"), 3));
        var before = notifiedRun();
        raw(25653, startPayload(5, List.of(6074, 6074, 6006, 6008, 6000, 6059), BACKUP));
        assertNotEquals(0, field(last(503, "PPILHCDBENO"), 3));
        request(23928);
        assertEquals(before, field(last(1892, "OAOCHBHBPAP"), 14));
        player.setSceneId(3);
        raw(25653, startPayload(5, TRIALS, BACKUP));
        assertNotEquals(0, field(last(503, "PPILHCDBENO"), 3));
        assertEquals(0, player.saves);
    }

    private RoleCombatRewards48 earned(int act) {
        // UID zero keeps GameItem.save offline while using the normal inventory and hint packets.
        player.setUid(0);
        var rewards = player.getPlayerProgress().getRoleCombatRewards();
        rewards.recordClear(thisMonth(), act);
        return rewards;
    }

    private static java.time.YearMonth thisMonth() {
        return java.time.YearMonth.from(
                Instant.now().atOffset(java.time.ZoneOffset.ofHours(8)).minusHours(4));
    }

    private void assertRewardHint(int reason, int gems, int mora) throws Exception {
        var hint =
                decode(
                        player.packets.stream()
                                .filter(PacketItemAddHintNotify.class::isInstance)
                                .findFirst()
                                .orElseThrow(),
                        22337,
                        "ItemAddHintNotify");
        assertEquals(reason, field(hint, 4));
        var totals = new HashMap<Integer, Integer>();
        for (var row : list(hint, 7)) totals.put((int) field(row, 2), (int) field(row, 1));
        assertEquals(gems, totals.get(201));
        assertEquals(mora, totals.get(202));
    }

    @Test
    void bothRewardTabsGrantRealItemsAndPersistAfterFinale() throws Exception {
        var rewards = earned(8);
        var acts = List.of(1, 2, 3, 4, 5, 6, 7, 8);
        raw(23195, new byte[] {0x32, 8, 1, 2, 3, 4, 5, 6, 7, 8});
        var season = last(20853, "JENCFDDOCLM");
        assertEquals(0, field(season, 9));
        assertEquals(acts, field(season, 3));
        assertRewardHint(117, 620, 400000);
        assertEquals(620, player.getPrimogems());
        assertEquals(400000, player.getMora());
        var bag = player.getInventory();
        assertEquals(3, bag.getItemCountById(206));
        assertEquals(15, bag.getItemCountById(105003));
        assertEquals(12, bag.getItemCountById(104338));
        assertEquals(6, bag.getItemCountById(104339));
        assertEquals(6, bag.getItemCountById(104344));
        var sync = (Message) field(findPacket(8638, "CJBHKGPJMMO"), 10);
        assertEquals(acts, field(sync, 7));
        assertTrue(list(sync, 1720).isEmpty());

        raw(730, new byte[] {0x5a, 8, 1, 2, 3, 4, 5, 6, 7, 8});
        var first = last(25526, "MHPLINFCJMI");
        assertEquals(0, field(first, 1));
        assertEquals(acts, field(first, 9));
        assertRewardHint(118, 1100, 640000);
        assertEquals(1720, player.getPrimogems());
        assertEquals(1040000, player.getMora());
        assertEquals(40, bag.getItemCountById(104003));
        assertEquals(4, bag.getItemCountById(107009));
        assertEquals(1, bag.getItemCountById(115040));
        request(23928);
        var brief = (Message) field(last(1892, "OAOCHBHBPAP"), 7);
        assertEquals(acts, field(brief, 7));
        assertEquals(acts, list(brief, 1720).stream().map(pair -> field(pair, 1)).toList());
        int savesAfterClaims = player.saves;
        assertTrue(savesAfterClaims >= 2); // Item history can also schedule a player save.
        request(730, 11, 3);
        assertNotEquals(0, field(last(25526, "MHPLINFCJMI"), 1));
        request(23195, 6, 8);
        assertNotEquals(0, field(last(20853, "JENCFDDOCLM"), 9));
        assertEquals(1720, player.getPrimogems());
        assertEquals(savesAfterClaims, player.saves);

        try (var client =
                com.mongodb.client.MongoClients.create(
                        "mongodb://127.0.0.1:1/?serverSelectionTimeoutMS=100")) {
            var mapper = dev.morphia.Morphia.createDatastore(client, "theatre_test").getMapper();
            mapper.map(PlayerProgress.class, RoleCombatRewards48.class);
            var document = mapper.toDocument(player.getPlayerProgress());
            var restored = mapper.fromDocument(PlayerProgress.class, document).getRoleCombatRewards();
            assertEquals(rewards.snapshot(thisMonth()), restored.snapshot(thisMonth()));
            assertNotEquals(0, restored.claim(player, thisMonth(), true, acts).result());
            assertNotEquals(0, restored.claim(player, thisMonth(), false, acts).result());
        }
    }

    @Test
    void duplicateAndOverlappingUnpackedBatchesOnlyGrantNewActs() throws Exception {
        earned(3);
        request(23195, 6, 1, 6, 1, 6, 2);
        assertEquals(List.of(1, 2), field(last(20853, "JENCFDDOCLM"), 3));
        request(23195, 6, 2, 6, 3);
        assertEquals(List.of(3), field(last(20853, "JENCFDDOCLM"), 3));
        assertEquals(220, player.getPrimogems());
        request(730, 11, 3);
        assertEquals(List.of(3), field(last(25526, "MHPLINFCJMI"), 9));
        assertEquals(420, player.getPrimogems());
    }

    @Test
    void simultaneousClaimsGrantOnlyOneCopy() throws Exception {
        var rewards = earned(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Callable<Integer> claim =
                    () -> rewards.claim(player, thisMonth(), false, List.of(1)).result();
            var results = pool.invokeAll(List.of(claim, claim));
            assertNotEquals(results.get(0).get() == 0, results.get(1).get() == 0);
            assertEquals(60, player.getPrimogems());
            assertEquals(50000, player.getMora());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void invalidOrUnearnedRequestsNeverPartiallyGrant() throws Exception {
        request(730, 11, 1);
        assertNotEquals(0, field(last(25526, "MHPLINFCJMI"), 1));
        var rewards = earned(2);
        for (byte[] invalid :
                List.of(
                        new byte[0],
                        new byte[] {48, 0},
                        new byte[] {48, 1, 48, 3},
                        new byte[] {50, 2, 1},
                        new byte[] {88, 1},
                        new byte[] {48, 9},
                        new byte[129])) {
            raw(23195, invalid);
            assertNotEquals(0, field(last(20853, "JENCFDDOCLM"), 9));
        }
        GAME_OPTIONS.questing.enabled = true;
        request(730, 11, 2);
        assertEquals(1620, field(last(25526, "MHPLINFCJMI"), 1));
        assertTrue(rewards.snapshot(thisMonth()).seasonClaimed().isEmpty());
        assertEquals(0, player.saves);
        assertEquals(0, player.getPrimogems());
    }

    @Test
    void currencyOverflowLeavesBothTracksClaimable() {
        var rewards = earned(1);
        player.setMora(Integer.MAX_VALUE);
        request(23195, 6, 1);
        assertEquals(0, player.getPrimogems());
        assertTrue(rewards.snapshot(thisMonth()).seasonClaimed().isEmpty());
        player.setMora(0);
        player.setPrimogems(Integer.MAX_VALUE);
        request(730, 11, 1);
        assertEquals(0, player.getMora());
        assertTrue(rewards.snapshot(thisMonth()).firstClaimed().isEmpty());
        assertEquals(0, player.saves);
    }

    @Test
    void missingRowsAndInsufficientMedalSpaceAllowRetry() throws Exception {
        var rewards = earned(3);
        var table = GameData.getRewardDataMap();
        var row = table.remove(700111);
        try {
            request(23195, 6, 1, 6, 3);
            assertNotEquals(0, field(last(20853, "JENCFDDOCLM"), 9));
        } finally {
            table.put(700111, row);
        }
        var bag = player.getInventory();
        var tab = emu.grasscutter.game.inventory.ItemType.ITEM_MATERIAL;
        bag.createInventoryTab(tab, new emu.grasscutter.game.inventory.MaterialInventoryTab(1));
        request(23195, 6, 3);
        assertNotEquals(0, field(last(20853, "JENCFDDOCLM"), 9));
        assertTrue(rewards.snapshot(thisMonth()).seasonClaimed().isEmpty());
        assertEquals(0, player.getPrimogems());
        assertEquals(0, player.saves);
        bag.createInventoryTab(tab, new emu.grasscutter.game.inventory.MaterialInventoryTab(2));
        request(23195, 6, 3);
        assertEquals(0, field(last(20853, "JENCFDDOCLM"), 9));
        assertEquals(100, player.getPrimogems());
    }

    @Test
    void monthlyResetKeepsFirstClearsAndDoesNotReopenOldSeason() throws Exception {
        var rewards = earned(6);
        request(23195, 6, 1);
        request(730, 11, 1);
        var next = thisMonth().plusMonths(1);
        var reset = next.atDay(1).atTime(4, 0).toInstant(java.time.ZoneOffset.ofHours(8));
        var before =
                (Message)
                        field(
                                decode(
                                        ActivityEntryMessages48.snapshot(player, reset.minusSeconds(1)),
                                        8638,
                                        "CJBHKGPJMMO"),
                                10);
        var after =
                (Message)
                        field(decode(ActivityEntryMessages48.snapshot(player, reset), 8638, "CJBHKGPJMMO"), 10);
        assertEquals(6, field(before, 6));
        assertEquals(0, field(after, 6));
        assertEquals(6, field(after, 1366));
        assertEquals(List.of(), field(after, 7));
        assertEquals(1, list(after, 1720).size());
        assertNotEquals(0, rewards.claim(player, next, false, List.of(1)).result());
        rewards.recordClear(next, 2);
        rewards.recordClear(thisMonth(), 6);
        assertEquals(2, rewards.snapshot(next).seasonBest());
        assertEquals(0, rewards.claim(player, next, false, List.of(1)).result());
        assertNotEquals(0, rewards.claim(player, next, true, List.of(1)).result());
        assertEquals(0, rewards.claim(player, next, true, List.of(6)).result());
    }

    @Test
    void noFakeRecordsOrSupportAvatars() throws Exception {
        request(9156);
        assertTrue(list(last(8627, "GGKGAENACKL"), 11).isEmpty());
        request(27282);
        assertTrue(list(last(1880, "PFAALNJPIPP"), 11).isEmpty());
    }
}
