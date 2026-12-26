package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.tower.TowerScheduleData;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.tower.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.TowerAllDataRspOuterClass.TowerAllDataRsp;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.send.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Real native requests, production routing and tower state; only persistence I/O is replaced. */
class TowerRecoveryV94Test {
    static final String SCHEMA = "tower-v94-4.8.pb";
    static final Gson JSON = new Gson();

    public static class MemoryPlayer extends Player {
        TowerData data;
        TowerManager manager;
        GameServer server;
        List<BasePacket> packets;
        String saved;
        int saves;

        @Override
        public TowerData getTowerData() {
            return data;
        }

        @Override
        public TowerManager getTowerManager() {
            return manager;
        }

        @Override
        public GameServer getServer() {
            return server;
        }

        @Override
        public void save() {
            saved = JSON.toJson(data);
            saves++;
        }

        @Override
        public void sendPacket(BasePacket packet) {
            packets.add(packet);
        }
    }

    GameServer server;
    GameServerPacketHandler router;
    GameSession session;
    MemoryPlayer player;
    TowerSystem system;
    TowerScheduleConfig config;
    Map<Integer, TowerScheduleData> previous;

    @BeforeEach
    void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        previous = new HashMap<>();
        var definitions =
                JSON.fromJson(
                        Files.readString(Path.of("resources/ExcelBinOutput/TowerScheduleExcelConfigData.json")),
                        TowerScheduleData[].class);
        for (var definition : definitions) {
            if (definition.getId() != 45 && definition.getId() != 46) continue;
            previous.put(definition.getId(), GameData.getTowerScheduleDataMap().get(definition.getId()));
            definition.onLoad();
            GameData.getTowerScheduleDataMap().put(definition.getId(), definition);
        }
        config =
                JSON.fromJson(
                        Files.readString(Path.of("src/main/resources/defaults/data/TowerSchedule.json")),
                        TowerScheduleConfig.class);
        config.setScheduleId(45);
        server = allocate(GameServer.class);
        system = allocate(TowerSystem.class);
        set(system, TowerSystem.class, "towerScheduleConfig", config);
        set(server, GameServer.class, "towerSystem", system);
        router = new GameServerPacketHandler(PacketHandler.class);
        player = newPlayer();
        session =
                new GameSession(server) {
                    @Override
                    public void send(BasePacket packet) {
                        player.packets.add(packet);
                    }
                };
        session.setPlayer(player);
        session.setState(GameSession.SessionState.ACTIVE);
    }

    MemoryPlayer newPlayer() throws Exception {
        var result = allocate(MemoryPlayer.class);
        result.data = new TowerData();
        result.manager = new TowerManager(result);
        result.server = server;
        result.packets = new ArrayList<>();
        return result;
    }

    @AfterEach
    void restore() {
        previous.forEach(
                (id, definition) -> {
                    if (definition == null) GameData.getTowerScheduleDataMap().remove((int) id);
                    else GameData.getTowerScheduleDataMap().put((int) id, definition);
                });
    }

    @Test
    void loginBriefMatchesFirstOpenWithoutConsumingInteraction() throws Exception {
        var wire = Protocol48.outbound(new PacketTowerBriefDataNotify(system, player.manager));
        assertEquals(25638, wire.getOpcode());
        var brief = UnknownFieldSet.parseFrom(wire.getData());
        assertEquals(0, player.saves);
        var response = open(true);
        assertEquals(true, field(response, 5));
        for (int[] tags : new int[][] {{15, 10}, {4, 339}, {9, 11}}) {
            assertEquals(
                    ((Integer) field(response, tags[1])).longValue(),
                    brief.getField(tags[0]).getVarintList().get(0).longValue());
        }
        assertEquals(false, field(open(true), 5));
    }

    DynamicMessage open(boolean interact) throws Exception {
        player.packets.clear();
        router.handle(
                session,
                4583,
                new byte[0],
                message(SCHEMA, "FOBBHIKIOAD", 7, interact ? 1 : 0).build().toByteArray());
        assertEquals(1, player.packets.size(), "The actual 4.8 all-data request must be handled");
        assertInstanceOf(PacketTowerAllDataRsp.class, player.packets.get(0));
        return reply(player.packets.get(0), 29293, "JJCGFAIFFAJ");
    }

    DynamicMessage reply(BasePacket packet, int opcode, String type) throws Exception {
        var wire = Protocol48.outbound(packet);
        assertNotNull(wire);
        assertEquals(opcode, wire.getOpcode());
        var decoded = parse(SCHEMA, type, wire.getData());
        assertTrue(decoded.getUnknownFields().asMap().isEmpty());
        return decoded;
    }

    @Test
    void actualOpenRequestReturnsScheduleFloorsTimesAndAnEmptyCurrentChallenge() throws Exception {
        var response = open(true);
        assertEquals(45, field(response, 10));
        assertEquals((int) (config.getScheduleStartTime().getTime() / 1000), field(response, 339));
        assertEquals((int) (config.getNextScheduleChangeTime().getTime() / 1000), field(response, 11));
        assertTrue(
                Integer.toUnsignedLong((Integer) field(response, 11)) > System.currentTimeMillis() / 1000);
        var times = (List<DynamicMessage>) field(response, 12);
        assertEquals(
                new HashSet<>(system.getScheduleFloors()),
                new HashSet<>(times.stream().map(entry -> (Integer) field(entry, 1)).toList()));
        for (var entry : times) assertEquals(field(response, 339), field(entry, 2));
        var current = (DynamicMessage) field(response, 13);
        assertEquals(true, field(current, 8));
        var records = (List<DynamicMessage>) field(response, 1);
        assertEquals(1, records.size());
        assertEquals(1001, field(records.get(0), 4));
        assertEquals(true, field(response, 5));
    }

    @Test
    void nonInteractiveRefreshDoesNotConsumeTheFirstOpening() throws Exception {
        assertEquals(false, field(open(false), 5));
        assertEquals(0, player.saves);
        assertEquals(true, field(open(true), 5));
        assertEquals(1, player.saves);
        assertEquals(false, field(open(true), 5));
        assertEquals(false, field(open(false), 5));
        assertEquals(1, player.saves);
    }

    @Test
    void firstOpeningIsSavedAndSurvivesReload() throws Exception {
        assertEquals(true, field(open(true), 5));
        assertNotNull(player.saved);
        player.data = JSON.fromJson(player.saved, TowerData.class);
        player.manager = new TowerManager(player);
        assertEquals(false, field(open(true), 5));
        assertEquals(1, player.saves);
    }

    @Test
    void firstInteractionBelongsToThePlayerAndSchedule() throws Exception {
        open(true);
        var original = player;
        player = newPlayer();
        session.setPlayer(player);
        assertEquals(true, field(open(true), 5));
        player = original;
        session.setPlayer(player);
        config.setScheduleId(46);
        assertEquals(false, field(open(false), 5));
        assertEquals(true, field(open(true), 5));
        assertEquals(false, field(open(true), 5));
        assertEquals(2, player.saves);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 3, 7})
    void viewingAndReloadingPreserveStarsAndClaimedRewards(int rewardProgress) throws Exception {
        var record = new TowerLevelRecord(1008).setLevelStars(22, 3).setLevelStars(23, 3);
        record.setFloorStarRewardProgress(rewardProgress);
        player.manager.getRecordMap().put(1008, record);
        open(true);
        player.data = JSON.fromJson(player.saved, TowerData.class);
        var response = open(true);
        assertEquals(false, field(response, 5));
        assertEquals(true, field(response, 8));
        var restored = player.manager.getRecordMap().get(1008);
        assertEquals(6, restored.getStarCount());
        assertEquals(rewardProgress, restored.getFloorStarRewardProgress());
        var nativeRecord =
                ((List<DynamicMessage>) field(response, 1))
                        .stream().filter(row -> field(row, 4).equals(1008)).findFirst().orElseThrow();
        assertEquals(rewardProgress, field(nativeRecord, 15));
        for (var level : (List<DynamicMessage>) field(nativeRecord, 1)) {
            assertTrue(Set.of(22, 23).contains(field(level, 6)));
            assertEquals(List.of(1, 2, 3), field(level, 8));
        }
    }

    @Test
    void theBookRequestGetsItsOwnResponseWithoutConsumingFirstInteraction() throws Exception {
        player.packets.clear();
        router.handle(session, 3538, new byte[0], message(SCHEMA, "KONGCLJGEHA").build().toByteArray());
        assertEquals(1, player.packets.size());
        assertInstanceOf(PacketTowerRecordHandbookRsp.class, player.packets.get(0));
        var response = reply(player.packets.get(0), 9448, "AHOHOGMBKHB");
        assertEquals(0, field(response, 3));
        assertEquals(List.of(), field(response, 6));
        assertEquals(0, player.saves);
        assertEquals(true, field(open(true), 5));
    }

    @Test
    void currentRecordIdentifiersSurviveTheWireBridge() throws Exception {
        var response = reply(new PacketTowerCurLevelRecordChangeNotify(1008, 3), 29651, "OCMJNIGOFEL");
        var current = (DynamicMessage) field(response, 1);
        assertEquals(1008, field(current, 11));
        assertEquals(3, field(current, 6));
        assertEquals(false, field(current, 8));
        var entered = reply(new PacketTowerEnterLevelRsp(1008, 3), 5078, "PKHDMGKOOJD");
        assertEquals(1008, field(entered, 8));
        assertEquals(3, field(entered, 6));
    }

    @Test
    void floorTimesAndSkippedRewardCountsUseDifferentNativeMaps() throws Exception {
        var model =
                TowerAllDataRsp.newBuilder()
                        .putFloorOpenTimeMap(1024, 1234567890)
                        .putSkipFloorGrantedRewardItemMap(201, 600)
                        .build();
        var response =
                parse(SCHEMA, "JJCGFAIFFAJ", Protocol48.outbound("TowerAllDataRsp", model.toByteArray()));
        assertEquals(1024, field(((List<DynamicMessage>) field(response, 12)).get(0), 1));
        assertEquals(1234567890, field(((List<DynamicMessage>) field(response, 12)).get(0), 2));
        assertEquals(201, field(((List<DynamicMessage>) field(response, 14)).get(0), 1));
        assertEquals(600, field(((List<DynamicMessage>) field(response, 14)).get(0), 2));
    }
}
