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
            if (GADGETS.contains(id))
                put(GameData.getGadgetDataMap(), id, JSON.fromJson(row, GadgetData.class));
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
        loadTable("AvatarCurve", AvatarCurveData.class, GameData.getAvatarCurveDataMap(), id -> true);
        loadTable(
                "WeaponCurve", WeaponCurveData.class, GameData.getWeaponCurveDataMap(), id -> id == 80);
        loadTable("AvatarSkill", AvatarSkillData.class, GameData.getAvatarSkillDataMap(), id -> true);
        loadTable(
                "AvatarSkillDepot",
                AvatarSkillDepotData.class,
                GameData.getAvatarSkillDepotDataMap(),
                id -> AVATARS.contains(10000000 + id / 100));
        loadTable("Avatar", AvatarData.class, GameData.getAvatarDataMap(), AVATARS::contains);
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
            return 60;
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
        Scripts() {
            super(null);
        }

        @Override
        public Future<?> callEvent(ScriptArgs args) {
            return null;
        }
    }

    static class Room extends Scene {
        World world;
        Scripts scripts;
        Map<Integer, GameEntity> fixtures;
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
            return 48000;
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
        room = (Room) memory.allocateInstance(Room.class);
        room.world = (World) memory.allocateInstance(World.class);
        var host = World.class.getDeclaredField("host");
        host.setAccessible(true);
        host.set(room.world, player);
        player.setWorld(room.world);
        room.scripts = (Scripts) memory.allocateInstance(Scripts.class);
        room.sent = new ArrayList<>();
        room.fixtures = new HashMap<>();
        player.setScene(room);
        player.setSceneId(48000);
        session = (Session) memory.allocateInstance(Session.class);
        session.player = player;
        router = (GameServerPacketHandler) memory.allocateInstance(GameServerPacketHandler.class);
        var h = GameServerPacketHandler.class.getDeclaredField("handlers");
        h.setAccessible(true);
        h.set(router, new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerRoleCombatGetInfoReq.class);
        router.registerPacketHandler(HandlerRoleCombatGetTrialAvatarReq.class);
        router.registerPacketHandler(HandlerRoleCombatGetFortuneReq.class);
        router.registerPacketHandler(HandlerRoleCombatSetParamReq.class);
        router.registerPacketHandler(HandlerRoleCombatGetRecordReq.class);
        router.registerPacketHandler(HandlerRoleCombatGetFriendListReq.class);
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
        assertFalse(rsp.hasField(rsp.getDescriptorForType().findFieldByNumber(14)));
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
    void noFakeRecordsOrSupportAvatars() throws Exception {
        request(9156);
        assertTrue(list(last(8627, "GGKGAENACKL"), 11).isEmpty());
        request(27282);
        assertTrue(list(last(1880, "PFAALNJPIPP"), 11).isEmpty());
    }
}
