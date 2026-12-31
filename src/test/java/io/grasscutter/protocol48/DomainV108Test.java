package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.Message;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.data.excels.dungeon.DungeonData;
import emu.grasscutter.data.excels.monster.MonsterData;
import emu.grasscutter.game.drop.DropSystem;
import emu.grasscutter.game.dungeons.*;
import emu.grasscutter.game.dungeons.dungeon_results.BaseDungeonResult.DungeonEndReason;
import emu.grasscutter.game.entity.EntityMonster;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.managers.ResinManager;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.GadgetInteractRspOuterClass.GadgetInteractRsp;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.GameServer;
import emu.grasscutter.server.packet.send.*;
import emu.grasscutter.utils.JsonUtils;
import it.unimi.dsi.fastutil.ints.*;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;

class DomainV108Test {
    static final Map<Integer, DungeonData> domains = new TreeMap<>();
    static Int2ObjectMap<DropTableData> previousTables;
    static Int2ObjectMap<MonsterData> previousMonsters;
    static DropSystem drops;

    @BeforeAll
    static void load() throws Exception {
        ReliquaryAffixesV60Test.loadResources();
        previousTables = new Int2ObjectOpenHashMap<>(GameData.getDropTableDataMap());
        previousMonsters = new Int2ObjectOpenHashMap<>(GameData.getMonsterDataMap());
        GameData.getDropTableDataMap().clear();
        for (String name : List.of("DropTable", "DropSubTable")) {
            for (var row :
                    JsonUtils.loadToList(
                            Path.of("resources/Server/" + name + "ExcelConfigData.json"), DropTableData.class))
                GameData.getDropTableDataMap().put(row.getId(), row);
        }
        var dir = Path.of("resources/ExcelBinOutput");
        for (var row :
                JsonUtils.loadToList(dir.resolve("MaterialExcelConfigData.json"), ItemData.class))
            GameData.getItemDataMap().put(row.getId(), row);
        for (var row :
                JsonUtils.loadToList(dir.resolve("MonsterExcelConfigData.json"), MonsterData.class))
            GameData.getMonsterDataMap().put(row.getId(), row);
        for (var row :
                JsonUtils.loadToList(dir.resolve("DungeonExcelConfigData.json"), DungeonData.class))
            if (DailyDungeonCompatibility.isMaterialDomain(row)) domains.put(row.getId(), row);
        drops = new DropSystem(null);
    }

    @AfterAll
    static void restore() throws Exception {
        GameData.getDropTableDataMap().clear();
        GameData.getDropTableDataMap().putAll(previousTables);
        GameData.getMonsterDataMap().clear();
        GameData.getMonsterDataMap().putAll(previousMonsters);
        ReliquaryAffixesV60Test.restoreResources();
    }

    static class ClockScene extends DailyDungeonCompatibilityTest.TestScene {
        int id, seconds;

        @Override
        public int getId() {
            return id;
        }

        @Override
        public int getSceneTimeSeconds() {
            return seconds;
        }
    }

    final DailyDungeonCompatibilityTest fixture = new DailyDungeonCompatibilityTest();
    ClockScene scene;

    @BeforeEach
    void setup() throws Exception {
        fixture.setup();
        scene = allocate(ClockScene.class);
        scene.scripts = fixture.scene.scripts;
        scene.scripts.scene = scene;
        scene.entities = new HashMap<>();
        scene.packets = new ArrayList<>();
        scene.players = fixture.scene.players;
        fixture.scene = scene;
    }

    @AfterEach
    void reset() {
        fixture.restore();
    }

    void enter(int id) {
        var data = domains.get(id);
        scene.id = data.getSceneId();
        scene.dungeon = new DungeonManager(scene, data);
        new DailyDungeonCompatibilityTest.TestCompatibility(scene.dungeon) {
            @Override
            protected EntityMonster createMonster(int id, Position pos, int config) {
                assertTrue(Math.abs(pos.getX()) <= 3.1 && pos.getZ() < 0 && pos.getZ() > -9);
                return super.createMonster(id, pos, config);
            }
        }.ensureEntry();
    }

    @ParameterizedTest
    @CsvSource({
        "5067,9.152,-46.816",
        "4463,9.152,-46.816",
        "4507,0,-40.416",
        "4483,9.15,-46.5",
        "4487,9.15,-46.5",
        "4513,9.15,-46.5"
    })
    void keyAndEnemiesInArenaAndTreeOnFarSide(int dungeon, float floor, float treeZ) {
        enter(dungeon);
        var key = fixture.gadget(70360010);
        assertNotNull(key);
        assertEquals(floor, key.pos.getY(), 0.01);
        assertEquals(0, key.pos.getZ(), 0.6);
        fixture.choose(key, 7);
        assertEquals(domains.get(dungeon).getPreviewMonsterList().length, fixture.enemies().size());
        assertNull(fixture.gadget(70340012));
        fixture.enemies().forEach(scene.getChallenge()::onMonsterDeath);
        var tree = fixture.gadget(70340012);
        assertNotNull(tree);
        assertEquals(treeZ, tree.pos.getZ(), 0.01);
        assertEquals(floor - 0.5, tree.pos.getY(), 0.1);
        assertEquals(28, scene.scripts.config.born_pos.getZ());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 17, 83, 197})
    void settlementSendsElapsedSecondsForSuccessfulAttempt(int seconds) throws Exception {
        enter(5067);
        scene.seconds = 45;
        fixture.choose(fixture.gadget(70360010), 7);
        scene.seconds = 52;
        scene.getChallenge().fail();
        scene.seconds = 78;
        fixture.choose(fixture.gadget(70360010), 7);
        scene.seconds += seconds;
        fixture.enemies().forEach(scene.getChallenge()::onMonsterDeath);
        scene.seconds += 8;
        new BasicDungeonSettleListener().onDungeonSettle(scene.dungeon, DungeonEndReason.COMPLETED);
        var wire = Protocol48.outbound(scene.packets.get(scene.packets.size() - 1));
        assertEquals(1764, wire.getOpcode());
        var result = parse(TowerSettlementV102Test.SCHEMA, "EAMKOKICMOO", wire.getData());
        assertEquals(seconds, field(result, 2));
        var map = (List<?>) field(result, 11);
        assertEquals(1, map.size());
        var entry = (Message) map.get(0);
        assertEquals(1, field(entry, 1));
        assertEquals(List.of(seconds), field((Message) field(entry, 2), 1));
    }

    static int count(List<GameItem> items, int id) {
        return items.stream().filter(i -> i.getItemId() == id).mapToInt(GameItem::getCount).sum();
    }

    @Test
    void lockedWorldStillMeasuresTheRun() throws Exception {
        var world = allocate(World.class);
        set(world, World.class, "timeLocked", true);
        set(scene, Scene.class, "world", world);
        enter(5067);
        fixture.choose(fixture.gadget(70360010), 7);
        set(
                scene.getChallenge(),
                emu.grasscutter.game.dungeons.challenge.WorldChallenge.class,
                "startedAtNanos",
                System.nanoTime() - 83_000_000_000L);
        fixture.enemies().forEach(scene.getChallenge()::onMonsterDeath);
        assertTrue(scene.getChallenge().getFinishedTime() >= 83);
        assertTrue(scene.getChallenge().getFinishedTime() < 88);
    }

    @Test
    void noCompletedChallengeUsesTheDungeonEntryTime() throws Exception {
        scene.dungeon = new DungeonManager(scene, domains.get(5067));
        set(scene.dungeon, DungeonManager.class, "startSceneTime", 37);
        scene.seconds = 125;
        new BasicDungeonSettleListener().onDungeonSettle(scene.dungeon, DungeonEndReason.COMPLETED);
        var wire = Protocol48.outbound(scene.packets.get(0));
        var result = parse(TowerSettlementV102Test.SCHEMA, "EAMKOKICMOO", wire.getData());
        assertEquals(88, field(result, 2));
    }

    @Test
    void normalAndCondensedRollsForEveryMaterialTable() {
        int missing = 0;
        for (var data : domains.values()) {
            if (!GameData.getDropTableDataMap().containsKey(data.getStatueDrop())) missing++;
            for (int n = 1; n <= 2; n++) {
                var items = drops.handleDungeonRewardDrop(data.getStatueDrop(), n == 2);
                String name = "dungeon " + data.getId() + " rolls " + n;
                assertEquals(100 * n, count(items, 102), name);
                assertTrue(count(items, 202) > 0 && count(items, 105) > 0, name);
                assertTrue(items.stream().anyMatch(i -> i.getItemType() != ItemType.ITEM_VIRTUAL), name);
                for (var item : items) {
                    if (item.getItemType() != ItemType.ITEM_RELIQUARY) continue;
                    assertEquals(1, item.getCount(), name);
                    assertTrue(item.getMainPropId() > 0, name);
                    assertEquals(
                            item.getItemData().getAppendPropNum(), item.getAppendPropIdList().size(), name);
                }
            }
        }
        assertEquals(238, domains.size());
        assertEquals(72, missing);
    }

    @ParameterizedTest
    @CsvSource({
        "5063,10001,10002,15027,15028",
        "5067,10006,10012,15029,15030",
        "4483,10001,10003,15031,15032",
        "4487,10004,10006,15033,15034",
        "4513,10002,10012,15035,15036",
        "5021,10001,10008,15037,15038"
    })
    void tierFourRollsAllThreeRaritiesFromTheRightSets(int id, int a, int b, int c, int d) {
        for (int n = 1; n <= 2; n++) {
            var items = drops.handleDungeonRewardDrop(domains.get(id).getStatueDrop(), n == 2);
            assertEquals(2525 * n, count(items, 202));
            assertEquals(20 * n, count(items, 105));
            var ranks = new int[6];
            for (var i : items) {
                if (i.getItemType() != ItemType.ITEM_RELIQUARY) continue;
                int rank = i.getItemData().getRankLevel();
                int set = i.getItemData().getSetId();
                assertTrue(
                        switch (rank) {
                            case 3 -> set == a || set == b;
                            case 4 -> Set.of(a, b, c, d).contains(set);
                            case 5 -> set == c || set == d;
                            default -> false;
                        });
                ranks[rank]++;
            }
            assertTrue(ranks[3] >= 3 * n && ranks[3] <= 4 * n);
            assertTrue(ranks[4] >= 2 * n && ranks[4] <= 3 * n);
            assertTrue(ranks[5] >= n && ranks[5] <= 2 * n);
        }
    }

    @ParameterizedTest
    @CsvSource({
        "4463,104338,3",
        "4493,104341,3",
        "4497,104344,3",
        "4473,114049,4",
        "4503,114053,4",
        "4507,114057,4"
    })
    void rotationAndHigherGradeMaterials(int dungeon, int base, int grades) {
        var items = drops.handleDungeonRewardDrop(domains.get(dungeon).getStatueDrop(), true);
        assertTrue(count(items, base) >= 4);
        int high = 0;
        for (var i : items) {
            if (i.getItemType() != ItemType.ITEM_MATERIAL || i.getItemId() == base) continue;
            assertTrue(i.getItemId() > base && i.getItemId() < base + grades);
            high += i.getCount();
        }
        assertTrue(high >= 2 * (grades - 1));
    }

    static class Bag extends Inventory {
        List<GameItem> granted = new ArrayList<>();

        Bag(Player player) {
            super(player);
        }

        @Override
        public void addItems(Collection<GameItem> items, ActionReason reason) {
            assertEquals(ActionReason.DungeonStatueDrop, reason);
            for (var item : items) {
                item.setOwner(getPlayer());
                granted.add(item);
            }
        }
    }

    static class Resin extends ResinManager {
        int ordinary, condensed;
        boolean enough = true;

        Resin(Player player) {
            super(player);
        }

        @Override
        public boolean useResin(int amount) {
            if (enough) ordinary += amount;
            return enough;
        }

        @Override
        public boolean useCondensedResin(int amount) {
            if (enough) condensed += amount;
            return enough;
        }
    }

    static class ClaimPlayer extends Player {
        ClockScene current;
        GameServer server;
        Bag bag;
        Resin resin;
        List<BasePacket> packets;

        @Override
        public GameServer getServer() {
            return server;
        }

        @Override
        public Scene getScene() {
            return current;
        }

        @Override
        public Inventory getInventory() {
            return bag;
        }

        @Override
        public ResinManager getResinManager() {
            return resin;
        }

        @Override
        public void sendPacket(BasePacket packet) {
            packets.add(packet);
        }
    }

    ClaimPlayer makePlayer(int uid) throws Exception {
        var player = allocate(ClaimPlayer.class);
        player.setUid(uid);
        player.current = scene;
        player.packets = new ArrayList<>();
        player.server = allocate(GameServer.class);
        set(player.server, GameServer.class, "dropSystem", drops);
        player.bag = new Bag(player);
        player.resin = new Resin(player);
        return player;
    }

    @ParameterizedTest
    @CsvSource({"1,false,1", "2,false,2", "0,true,2"})
    void statueCostCapacitySingleClaimAndNativeRewardList(int type, boolean legacy, int n)
            throws Exception {
        enter(5067);
        var player = makePlayer(88);
        assertEquals(Retcode.RET_DUNGEON_NOT_SUCCEED, scene.dungeon.claimStatueDrops(player, false, 0));
        fixture.choose(fixture.gadget(70360010), 7);
        fixture.enemies().forEach(scene.getChallenge()::onMonsterDeath);
        var tree = fixture.gadget(70340012);
        var request =
                GadgetInteractReq.newBuilder()
                        .setResinCostTypeValue(type)
                        .setIsUseCondenseResin(legacy)
                        .build();
        player.bag.createInventoryTab(ItemType.ITEM_RELIQUARY, new EquipInventoryTab(1));
        tree.getContent().onInteract(player, request);
        assertEquals(
                Retcode.RET_ITEM_EXCEED_LIMIT_VALUE,
                GadgetInteractRsp.parseFrom(player.packets.get(0).getData()).getRetcode());
        assertTrue(player.bag.granted.isEmpty());
        assertEquals(0, player.resin.ordinary + player.resin.condensed);
        player.bag.createInventoryTab(ItemType.ITEM_RELIQUARY, new EquipInventoryTab(100));
        player.resin.enough = false;
        assertEquals(Retcode.RET_RESIN_NOT_ENOUGH, scene.dungeon.claimStatueDrops(player, n == 2, 0));
        assertTrue(player.bag.granted.isEmpty());
        player.resin.enough = true;
        tree.getContent().onInteract(player, request);
        assertEquals(
                Retcode.RET_GADGET_STATUE_OPENED, scene.dungeon.claimStatueDrops(player, n == 2, 0));
        assertEquals(n == 1 ? 20 : 0, player.resin.ordinary);
        assertEquals(n == 2 ? 1 : 0, player.resin.condensed);
        var items = player.bag.granted;
        assertEquals(100 * n, count(items, 102));
        assertTrue(items.size() >= 3 + 6 * n);
        assertEquals(items.size(), items.stream().map(GameItem::getGuid).distinct().count());
        var wire = Protocol48.outbound(player.packets.get(1));
        assertEquals(7812, wire.getOpcode());
        assertEquals(
                items.size(),
                UnknownFieldSet.parseFrom(wire.getData()).getField(6).getLengthDelimitedList().size());
        assertEquals(Retcode.RET_SUCC, scene.dungeon.claimStatueDrops(makePlayer(89), false, 0));
    }

    @Test
    void nonMaterialStatueRejectsFullBagBeforeResinAndAllowsRetry() throws Exception {
        var data = DailyDungeonCompatibilityTest.JSON.fromJson(
                "{\"id\":987654,\"statueCostID\":106,\"statueCostCount\":40}", DungeonData.class);
        var preview = new RewardPreviewData();
        set(preview, RewardPreviewData.class, "previewItemsArray",
                new emu.grasscutter.data.common.ItemParamData[] {
                    new emu.grasscutter.data.common.ItemParamData(104011, 2)
                });
        set(data, DungeonData.class, "rewardPreviewData", preview);
        var manager = new DungeonManager(scene, data);
        var player = makePlayer(91);
        player.bag.createInventoryTab(ItemType.ITEM_MATERIAL, new MaterialInventoryTab(0));
        assertEquals(Retcode.RET_ITEM_EXCEED_LIMIT, manager.claimStatueDrops(player, false, 0));
        assertEquals(0, player.resin.ordinary);
        assertTrue(player.bag.granted.isEmpty());
        player.bag.createInventoryTab(ItemType.ITEM_MATERIAL, new MaterialInventoryTab(1));
        assertEquals(Retcode.RET_SUCC, manager.claimStatueDrops(player, false, 0));
        assertEquals(40, player.resin.ordinary);
        assertEquals(2, count(player.bag.granted, 104011));
        assertEquals(Retcode.RET_GADGET_STATUE_OPENED, manager.claimStatueDrops(player, false, 0));
    }

    @Test
    void missingSourceDoesNotCostResinOrConsumeClaim() throws Exception {
        enter(5067);
        fixture.choose(fixture.gadget(70360010), 7);
        fixture.enemies().forEach(scene.getChallenge()::onMonsterDeath);
        var player = makePlayer(91);
        var tables = GameData.getDropTableDataMap();
        var source = tables.remove(85145500);
        try {
            assertEquals(Retcode.RET_SVR_ERROR, scene.dungeon.claimStatueDrops(player, false, 0));
            assertTrue(player.bag.granted.isEmpty());
            assertEquals(0, player.resin.ordinary);
        } finally {
            tables.put(85145500, source);
        }
        assertEquals(Retcode.RET_SUCC, scene.dungeon.claimStatueDrops(player, false, 0));
        assertEquals(20, player.resin.ordinary);
    }

    @Test
    void nativeTableWinsAndEqualArtifactIdsProduceSeparateObjects() {
        int id = domains.get(5067).getStatueDrop();
        var tables = GameData.getDropTableDataMap();
        var actual =
                DailyDungeonCompatibilityTest.JSON.fromJson(
                        "{\"id\":85345500,\"randomType\":1,\"dropVec\":[{\"itemId\":29513,\"countRange\":\"2\",\"weight\":10000}]}",
                        DropTableData.class);
        var old = tables.put(id, actual);
        try {
            var rewards = drops.handleDungeonRewardDrop(id, true);
            assertEquals(4, rewards.size());
            assertTrue(rewards.stream().allMatch(i -> i.getItemId() == 29513 && i.getCount() == 1));
            assertEquals(4, new HashSet<>(rewards).size());
        } finally {
            if (old == null) tables.remove(id);
            else tables.put(id, old);
        }
    }
}
