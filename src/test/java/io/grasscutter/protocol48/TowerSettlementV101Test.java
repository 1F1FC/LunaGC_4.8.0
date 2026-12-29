package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.dungeon.DungeonData;
import emu.grasscutter.data.excels.tower.*;
import emu.grasscutter.game.dungeons.*;
import emu.grasscutter.game.dungeons.challenge.WorldChallenge;
import emu.grasscutter.game.dungeons.dungeon_results.BaseDungeonResult.DungeonEndReason;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.tower.*;
import emu.grasscutter.game.world.Scene;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.TowerEnterLevelRspOuterClass.TowerEnterLevelRsp;
import emu.grasscutter.net.proto.TowerFloorRecordChangeNotifyOuterClass.TowerFloorRecordChangeNotify;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.scripts.SceneScriptManager;
import emu.grasscutter.scripts.data.SceneGroup;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;

/**
 * Actual tower state and settle listener; only scene transfer, time and persistence use boundaries.
 */
class TowerSettlementV101Test extends TowerRecoveryV94Test {
    static final String END_SCHEMA = "tower-settlement-v102-4.8.pb";

    static class FlowPlayer extends MemoryPlayer {
        TeamManager teams;

        @Override
        public TeamManager getTeamManager() {
            return teams;
        }

        @Override
        public int getSceneId() {
            return 3;
        }
    }

    static class FlowTower extends TowerManager {
        List<Integer> entered = new ArrayList<>();

        FlowTower(Player player) {
            super(player);
        }

        @Override
        public void enterLevel(int point) {
            var level = getCurrentTowerLevelDataMap();
            if (level == null) super.enterLevel(point);
            else entered.add(level.getDungeonId());
        }
    }

    static class ClockScene extends Scene {
        ClockScene() {
            super(null, null);
        }

        @Override
        public int getSceneTimeSeconds() {
            return 10;
        }
    }

    static class StageScript extends SceneScriptManager {
        int stage;

        StageScript() {
            super(null);
        }

        @Override
        public Map<String, Integer> getVariables(int group) {
            return Map.of("stage", stage);
        }
    }

    Map<Integer, TowerLevelData> oldLevels;
    Map<Integer, TowerFloorData> oldFloors;

    @Override
    MemoryPlayer newPlayer() throws Exception {
        var result = allocate(FlowPlayer.class);
        result.data = new TowerData();
        result.manager = new FlowTower(result);
        result.server = server;
        result.packets = new ArrayList<>();
        result.teams = new TeamManager();
        return result;
    }

    @BeforeEach
    void loadTowerDefinitions() throws Exception {
        oldLevels = new HashMap<>(GameData.getTowerLevelDataMap());
        oldFloors = new HashMap<>(GameData.getTowerFloorDataMap());
        for (var row :
                JSON.fromJson(
                        Files.readString(Path.of("resources/ExcelBinOutput/TowerLevelExcelConfigData.json")),
                        TowerLevelData[].class)) {
            GameData.getTowerLevelDataMap().put(row.getId(), row);
        }
        for (var row :
                JSON.fromJson(
                        Files.readString(Path.of("resources/ExcelBinOutput/TowerFloorExcelConfigData.json")),
                        TowerFloorData[].class)) {
            GameData.getTowerFloorDataMap().put(row.getId(), row);
        }
    }

    @AfterEach
    void restoreTowerDefinitions() {
        GameData.getTowerLevelDataMap().clear();
        GameData.getTowerLevelDataMap().putAll(oldLevels);
        GameData.getTowerFloorDataMap().clear();
        GameData.getTowerFloorDataMap().putAll(oldFloors);
    }

    void select(int floor) {
        player.manager.teamSelect(floor, List.of());
    }

    DungeonManager dungeon(boolean challengePresent) throws Exception {
        var scene = allocate(ClockScene.class);
        set(scene, Scene.class, "players", List.of(player));
        set(scene, Scene.class, "loadedGroups", new HashSet<SceneGroup>());
        player.setScene(scene);
        if (challengePresent) {
            var challenge = allocate(WorldChallenge.class);
            challenge.setTimeLimit(600);
            challenge.setStartedAt(0);
            challenge.setFinishedTime(10);
            challenge.setSuccess(true);
            scene.setChallenge(challenge);
        }
        var data =
                JSON.fromJson(
                        "{\"id\":" + player.manager.getCurrentTowerLevelDataMap().getDungeonId() + "}",
                        DungeonData.class);
        var manager = new DungeonManager(scene, data);
        manager.setTowerDungeon(true);
        scene.setDungeonManager(manager);
        return manager;
    }

    DynamicMessage settle(DungeonEndReason reason, boolean challengePresent) throws Exception {
        player.packets.clear();
        new TowerDungeonSettleListener().onDungeonSettle(dungeon(challengePresent), reason);
        return endPacket();
    }

    DynamicMessage endPacket() throws Exception {
        var packet =
                player.packets.stream()
                        .filter(p -> p.getClass().getSimpleName().equals("PacketDungeonSettleNotify"))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("No dungeon settlement envelope was sent"));
        var wire = Protocol48.outbound(packet);
        assertNotNull(wire);
        assertEquals(1764, wire.getOpcode());
        var envelope = parse(END_SCHEMA, "EAMKOKICMOO", wire.getData());
        assertTrue(envelope.getUnknownFields().asMap().isEmpty());
        var detail = envelope.getDescriptorForType().findFieldByNumber(1767);
        assertEquals(detail, envelope.getOneofFieldDescriptor(detail.getContainingOneof()));
        var message = (DynamicMessage) envelope.getField(detail);
        assertTrue(message.getUnknownFields().asMap().isEmpty());
        assertEquals(field(envelope, 10), field(message, 1));
        assertEquals(
                player.getScene().getDungeonManager().getDungeonData().getId(), field(envelope, 3));
        return message;
    }

    @Test
    void threeChambersSettleThenUnlockTheNextFloorWithoutAFourthChamber() throws Exception {
        select(1001);
        for (int chamber = 1; chamber <= 3; chamber++) {
            assertEquals(chamber, player.manager.getCurrentLevel());
            assertEquals(chamber, player.manager.getCurrentLevelId());
            var message = settle(DungeonEndReason.COMPLETED, true);
            assertEquals(true, field(message, 1));
            assertEquals(chamber < 3 ? 1 : 2, field(message, 6));
            assertEquals(chamber < 3 ? 0 : 1002, field(message, 3));
            assertEquals(List.of(1, 2, 3), field(message, 11));
            assertEquals(3, player.manager.getRecordMap().get(1001).getLevelStars(chamber));
        }
        assertEquals(9, player.manager.getRecordMap().get(1001).getStarCount());
        assertTrue(player.manager.getRecordMap().containsKey(1002));
        assertTrue(
                player.packets.stream()
                        .filter(p -> p.getOpcode() == PacketOpcodes.TowerFloorRecordChangeNotify)
                        .map(
                                p -> {
                                    try {
                                        return TowerFloorRecordChangeNotify.parseFrom(p.getData());
                                    } catch (InvalidProtocolBufferException e) {
                                        throw new AssertionError(e);
                                    }
                                })
                        .anyMatch(
                                p ->
                                        p.getTowerFloorRecordListList().stream().anyMatch(f -> f.getFloorId() == 1002)),
                "Newly unlocked floor must be sent to the client immediately");
        assertNull(player.manager.getCurrentTowerLevelDataMap());
        assertFalse(player.manager.hasNextLevel());
        router.handle(session, 22322, new byte[0], HexFormat.of().parseHex("782d"));
        var flow = (FlowTower) player.manager;
        assertTrue(flow.entered.isEmpty(), "Completed floor cannot hand off into the adjacent floor");
        var rejection = player.packets.get(player.packets.size() - 1);
        assertNotEquals(0, TowerEnterLevelRsp.parseFrom(rejection.getData()).getRetcode());
        // The end-win next-floor button opens team selection, then the verified entry request.
        select(1002);
        router.handle(session, 22322, new byte[0], HexFormat.of().parseHex("782d"));
        assertEquals(1002, player.manager.getCurrentFloorId());
        assertEquals(1, player.manager.getCurrentLevel());
        assertEquals(List.of(3311), flow.entered);
    }

    @Test
    void nextChamberButtonUsesTheAdvancedChamberWithinTheSameFloor() throws Exception {
        select(1001);
        settle(DungeonEndReason.COMPLETED, true);
        router.handle(session, 22322, new byte[0], HexFormat.of().parseHex("782d"));
        assertEquals(List.of(3410), ((FlowTower) player.manager).entered);
        assertEquals(1001, player.manager.getCurrentFloorId());
    }

    @Test
    void zeroStarClearIsSavedAndCanContinueButDoesNotUnlockTheNextFloor() throws Exception {
        select(1001);
        for (int i = 0; i < 3; i++) {
            var message = settle(DungeonEndReason.COMPLETED, false);
            assertEquals(true, field(message, 1));
            assertEquals(i < 2 ? 1 : 0, field(message, 6));
            assertEquals(0, field(message, 3));
        }
        assertEquals(
                Map.of(1, 0, 2, 0, 3, 0), player.manager.getRecordMap().get(1001).getPassedLevelMap());
        assertFalse(player.manager.getRecordMap().containsKey(1002));
    }

    @Test
    void failedOrQuitRunHasNativeSettlementWithoutAdvancing() throws Exception {
        for (var reason : List.of(DungeonEndReason.FAILED, DungeonEndReason.QUIT)) {
            select(1001);
            var message = settle(reason, false);
            assertEquals(false, field(message, 1));
            assertEquals(0, field(message, 6));
            assertEquals(List.of(), field(message, 5));
            assertEquals(1, player.manager.getCurrentLevel());
            assertTrue(player.manager.getRecordMap().get(1001).getPassedLevelMap().isEmpty());
        }
    }

    @Test
    void mirrorUpperHalfDoesNotSettleAndRepeatedLowerHalfDoesNotAdvanceTwice() throws Exception {
        select(1001);
        var dungeon = dungeon(true);
        var scripts = allocate(StageScript.class);
        scripts.stage = 1;
        set(dungeon.getScene(), Scene.class, "scriptManager", scripts);
        dungeon.getScene().getLoadedGroups().add(SceneGroup.of(233100001));
        var listener = new TowerDungeonSettleListener();
        player.packets.clear();
        listener.onDungeonSettle(dungeon, DungeonEndReason.COMPLETED);
        assertTrue(player.packets.isEmpty());
        assertEquals(1, player.manager.getCurrentLevel());
        scripts.stage = 2;
        listener.onDungeonSettle(dungeon, DungeonEndReason.COMPLETED);
        endPacket();
        int count = player.packets.size();
        listener.onDungeonSettle(dungeon, DungeonEndReason.COMPLETED);
        assertEquals(count, player.packets.size());
        assertEquals(2, player.manager.getCurrentLevel());
    }

    @Test
    void lastFloorDoesNotCreateFloorZeroOrOfferAnotherFloor() throws Exception {
        int floor = system.getAllFloors().get(system.getAllFloors().size() - 1);
        select(floor);
        for (int i = 0; i < 3; i++) {
            var message = settle(DungeonEndReason.COMPLETED, true);
            assertEquals(i < 2 ? 1 : 0, field(message, 6));
            assertEquals(0, field(message, 3));
        }
        assertFalse(player.manager.getRecordMap().containsKey(0));
        assertNull(player.manager.getCurrentTowerLevelDataMap());
    }

    @Test
    void lookupUsesFloorGroupAndIndexEvenWhenLevelIdsAreNotConsecutive() throws Exception {
        select(1001);
        GameData.getTowerLevelDataMap().remove(2);
        var changed =
                JSON.fromJson(
                        "{\"levelId\":900002,\"levelGroupId\":1,\"levelIndex\":2,\"dungeonId\":3410}",
                        TowerLevelData.class);
        GameData.getTowerLevelDataMap().put(changed.getId(), changed);
        settle(DungeonEndReason.COMPLETED, true);
        assertEquals(900002, player.manager.getCurrentLevelId());
        assertEquals(3410, player.manager.getCurrentTowerLevelDataMap().getDungeonId());
    }

    @Test
    void managerAloneStopsAtTheFloorBoundaryAndSendsTheUnlock() {
        select(1001);
        for (int i = 0; i < 3; i++) player.manager.notifyCurLevelRecordChangeWhenDone(2);
        assertNull(player.manager.getCurrentTowerLevelDataMap());
        assertEquals(0, player.manager.getCurrentLevelId());
        assertEquals(6, player.manager.getRecordMap().get(1001).getStarCount());
        assertTrue(player.manager.getRecordMap().containsKey(1002));
        assertFalse(player.manager.getRecordMap().containsKey(0));
    }

    @Test
    void legacyCrossFloorClearsAreMovedAndBestScoresAndRewardsArePreserved() {
        var first = new TowerLevelRecord(1001);
        for (int level = 1; level <= 6; level++) first.setLevelStars(level, 2);
        first.setFloorStarRewardProgress(1);
        var second = new TowerLevelRecord(1002).setLevelStars(4, 3);
        second.setFloorStarRewardProgress(2);
        player.manager.getRecordMap().put(1001, first);
        player.manager.getRecordMap().put(1002, second);
        player.manager.repairLegacyProgress();
        assertEquals(Map.of(1, 2, 2, 2, 3, 2), first.getPassedLevelMap());
        assertEquals(Map.of(4, 3, 5, 2, 6, 2), second.getPassedLevelMap());
        assertEquals(1, first.getFloorStarRewardProgress());
        assertEquals(2, second.getFloorStarRewardProgress());
        assertTrue(player.manager.getRecordMap().containsKey(1003));
        assertEquals(1, player.saves);
        player.manager.repairLegacyProgress();
        assertEquals(1, player.saves, "Recovery is idempotent");
    }

    @Test
    void loginRecoversAMissingUnlockButDoesNotUnlockFromAnIncompleteFloor() {
        var record = new TowerLevelRecord(1001).setLevelStars(1, 3).setLevelStars(2, 3);
        player.manager.getRecordMap().put(1001, record);
        player.manager.onPlayerLogin();
        assertFalse(player.manager.getRecordMap().containsKey(1002));
        record.setLevelStars(3, 0);
        player.manager.onPlayerLogin();
        assertTrue(player.manager.getRecordMap().containsKey(1002));
        assertEquals(1, player.saves);
    }
}
