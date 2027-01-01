package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.ByteString;
import com.google.protobuf.Message;
import com.google.protobuf.UnknownFieldSet;
import com.mongodb.client.*;
import dev.morphia.*;
import dev.morphia.mapping.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.data.excels.activity.ActivityWatcherData;
import emu.grasscutter.database.*;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.activity.condition.ActivityConditionExecutor;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.net.proto48.Protocol48;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Native client requests through the real scene, furniture inventory and activity persistence model. */
class FairyTalesToyDrawTest extends FairyTalesGiftBoxFixture {
    private static final int SCHEDULE = 2032001;
    private static final String SCHEMA = "fairy-tales-toy-4.8.pb";
    private static final Map<Integer, ItemData> items = new HashMap<>();
    private static final Map<Integer, ActivityWatcherData> watchers = new HashMap<>();
    private static MongoClient client;
    private static Mapper mapper;
    private PlayerActivityData data;
    private Datastore datastore;
    private final Queue<Object> saves = new ConcurrentLinkedQueue<>();

    @Override
    BorealFlurryV135Test.Host createHost() {
        return new BorealFlurryV135Test.Host() {
            @Override public void save() { saves.add(this); } // Inventory records first acquisition.
        };
    }

    @BeforeAll
    static void loadTables() throws Exception {
        var gson = new Gson();
        var root = Path.of("resources/ExcelBinOutput");
        for (var row : JsonParser.parseString(Files.readString(
                root.resolve("HomeWorldFurnitureExcelConfigData.json"))).getAsJsonArray()) {
            int id = row.getAsJsonObject().get("id").getAsInt();
            if (id < 374740 || id > 374778) continue;
            var item = gson.fromJson(row, ItemData.class);
            item.onLoad();
            items.put(id, GameData.getItemDataMap().put(id, item));
        }
        assertEquals(39, items.size());
        for (var row : JsonParser.parseString(Files.readString(
                root.resolve("NewActivityWatcherConfigData.json"))).getAsJsonArray()) {
            int id = row.getAsJsonObject().get("id").getAsInt();
            if (id < 12032050 || id > 12032309) continue;
            var watcher = gson.fromJson(row, ActivityWatcherData.class);
            watcher.onLoad();
            watchers.put(id, GameData.getActivityWatcherDataMap().put(id, watcher));
        }
        client = MongoClients.create("mongodb://127.0.0.1:1/?serverSelectionTimeoutMS=100&connectTimeoutMS=100");
        mapper = Morphia.createDatastore(client, "toy_draw_test",
                MapperOptions.builder().storeEmpties(true).storeNulls(false).build()).getMapper();
        mapper.map(PlayerActivityData.class, PlayerActivityData.WatcherInfo.class,
                PlayerActivityData.FairyTalesHatRecord.class, GameItem.class);
    }

    @AfterAll
    static void restoreTables() {
        client.close();
        items.forEach((id, old) -> {
            if (old == null) GameData.getItemDataMap().remove(id.intValue());
            else GameData.getItemDataMap().put(id.intValue(), old);
        });
        watchers.forEach((id, old) -> {
            if (old == null) GameData.getActivityWatcherDataMap().remove(id.intValue());
            else GameData.getActivityWatcherDataMap().put(id.intValue(), old);
        });
    }

    @BeforeEach
    void prepareDraw() throws Exception {
        datastore = DatabaseManager.getGameDatastore();
        set(null, DatabaseManager.class, "gameDatastore", Proxy.newProxyInstance(
                Datastore.class.getClassLoader(), new Class<?>[] {Datastore.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("save")) throw new UnsupportedOperationException(method.getName());
                    saves.add(args[0]);
                    return args[0];
                }));
        var handler = new DefaultActivityHandler();
        handler.setActivityConfigItem(schedule);
        schedule.setActivityHandler(handler);
        set(host.activities, ActivityManager.class, "conditionExecutor", new ActivityConditionExecutor() {
            public List<Integer> getMeetActivitiesConditions(List<Integer> ids) { return List.of(); }
            public boolean meetsCondition(int id) { return false; }
        });
        data = PlayerActivityData.of().uid(host.getUid()).activityId(2032).watcherInfoMap(new HashMap<>()).build();
        set(host.activities, ActivityManager.class, "playerActivityDataMap", new HashMap<>(Map.of(2032, data)));
    }

    private void flushWrites() throws Exception {
        var executor = (ThreadPoolExecutor) DatabaseHelper.getEventExecutor();
        var barrier = new CyclicBarrier(executor.getCorePoolSize() + 1);
        for (int i = 0; i < executor.getCorePoolSize(); i++)
            executor.submit(() -> barrier.await(5, TimeUnit.SECONDS));
        barrier.await(5, TimeUnit.SECONDS);
    }

    @AfterEach
    void restoreDatabase() throws Exception {
        try {
            flushWrites();
        } finally {
            set(null, DatabaseManager.class, "gameDatastore", datastore);
        }
    }

    private Message route(byte[] bytes) throws Exception {
        host.sent.clear();
        router.handle(session, 27582, new byte[0], bytes);
        var reply = parse(SCHEMA, "CLGBHFOOGOH", message(20465).toByteArray());
        assertTrue(reply.getUnknownFields().asMap().isEmpty());
        return reply;
    }

    private Message draw(int area, int count) throws Exception {
        var req = NativeProtocolFixture.message(SCHEMA, "MHGFPBHMKJB", 1, count, 14, area).build();
        var reply = route(req.toByteArray());
        assertEquals(area, field(reply, 5));
        assertEquals(count, field(reply, 7));
        return reply;
    }

    private Message toy(byte[] info) throws Exception {
        return (Message) field((Message) field(parse(SCHEMA, "PPEILGPDKBG", info), 1128), 9);
    }

    private Message current() throws Exception {
        var info = host.activities.getInfoProtoByActivityId(2032);
        return toy(Protocol48.outbound("ActivityInfo", info.toByteArray()));
    }

    private void remaining(Message toy, int... expected) {
        var areas = (List<?>) field(toy, 14);
        assertEquals(3, areas.size());
        for (int i = 0; i < 3; i++) {
            var area = (Message) areas.get(i);
            assertEquals(i + 1, field(area, 2));
            assertEquals(expected[i], field(area, 10));
            assertTrue(((List<?>) field(area, 5)).isEmpty());
        }
    }

    private void visit(int area) {
        host.getPosition().set(host.activities.getOpenGiftBoxes().get(area - 1).center());
        assertNotNull(tick());
    }

    // Build the 4.8 fields independently of the server's generated custom gadget classes.
    private static ByteString node(int part, String slot, int parent) {
        return UnknownFieldSet.newBuilder()
                .addField(1, UnknownFieldSet.Field.newBuilder().addVarint(parent).build())
                .mergeVarintField(2, part)
                .mergeLengthDelimitedField(3, ByteString.copyFromUtf8(slot)).build().toByteString();
    }

    private static ByteString tree(ByteString... nodes) {
        var tree = UnknownFieldSet.newBuilder();
        for (var node : nodes) tree.mergeLengthDelimitedField(1, node);
        return tree.build().toByteString();
    }

    private void place(int id, ByteString tree, boolean success) throws Exception {
        var request = UnknownFieldSet.newBuilder().mergeVarintField(13, id);
        if (tree != null) request.mergeLengthDelimitedField(12, tree);
        host.sent.clear();
        router.handle(session, 24437, new byte[0], request.build().toByteArray());
        var response = message(26928);
        assertEquals(id, number(response, 2));
        assertEquals(success, number(response, 4) == 0);
        if (success) {
            var update = message(26909);
            assertEquals(id, number(update, 5));
            assertEquals(tree, child(update, 8).toByteString());
            assertEquals(26928, host.sent.get(host.sent.size() - 1).getOpcode());
        } else {
            assertEquals(1, host.sent.size());
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3})
    void shelfPlacementSurvivesReloadAndClearingKeepsCompletedProgress(int area) throws Exception {
        visit(area);
        host.getPosition().set(shelf().getPosition());
        int item = 374740 + 13 * (area - 1);
        int part = 10120 + 13 * (area - 1);
        int watcher = 12032303 + 3 * (area - 1);
        int entity = shelf().getId();
        var nodes = new ByteString[8];
        data.addFairyTalesCoins(SCHEDULE, 176, 10);
        for (int i = 0; i < 8; i++) {
            assertTrue(host.getInventory().addItem(item + i));
            nodes[i] = node(part + i, "Booth" + area + (i + 1), -1);
        }
        place(entity, tree(nodes[0]), true);
        place(entity, tree(nodes[0]), true);
        assertEquals(1, data.getWatcherInfoMap().get(watcher).getCurProgress());
        place(entity, tree(nodes), true);
        assertEquals(8, data.getWatcherInfoMap().get(watcher).getCurProgress());
        assertTrue(data.getWatcherInfoMap().get(watcher).isFinished());
        assertEquals(10, balance());
        for (int i = 0; i < 8; i++)
            assertEquals(1, host.getInventory().getItemById(item + i).getCount());
        assertTrue(data.getFairyTalesDraws(SCHEDULE).isEmpty());
        flushWrites();
        assertTrue(saves.stream().anyMatch(PlayerActivityData.class::isInstance));
        data = mapper.fromDocument(PlayerActivityData.class, mapper.toDocument(data));
        host.activities.getPlayerActivityDataMap().put(2032, data);
        visit(area % 3 + 1);
        assertEquals(0, shelf().toProto().getGadget().getCustomGadgetTreeInfo().getNodeListCount());
        host.sent.clear();
        visit(area);
        assertNotEquals(entity, shelf().getId());
        var entry = UnknownFieldSet.parseFrom(message(21014).getField(8).getLengthDelimitedList().get(1));
        assertEquals(tree(nodes), child(child(entry, 13), 60).toByteString());
        host.getPosition().set(shelf().getPosition());
        place(entity, tree(), false);
        place(shelf().getId(), tree(), true);
        assertTrue(data.getWatcherInfoMap().get(watcher).isFinished());
        assertEquals(0, shelf().toProto().getGadget().getCustomGadgetTreeInfo().getNodeListCount());
        data.getWatcherInfoMap().get(watcher).setTakenReward(true);
        schedule.setScheduleId(SCHEDULE + 1);
        current();
        assertFalse(data.getWatcherInfoMap().get(watcher).isTakenReward());
        assertFalse(data.getWatcherInfoMap().get(watcher).isFinished());
        assertNull(data.getFairyTalesShelf(SCHEDULE, area));
    }

    @Test
    void rejectsInvalidShelvesWithoutChangingTheLastLayout() throws Exception {
        visit(1);
        var stand = shelf();
        int id = stand.getId();
        host.getPosition().set(stand.getPosition());
        var first = node(10120, "Booth11", -1);
        place(id, tree(first), false);
        assertTrue(host.getInventory().addItem(374740));
        assertTrue(host.getInventory().addItem(374753));
        place(id, tree(first), true);
        place(id, null, false);
        place(id, ByteString.copyFrom(new byte[] {10, -128}), false);
        place(id, tree(first, first), false);
        place(id, tree(first, node(10120, "Booth12", -1)), false);
        place(id, tree(node(10120, "Booth11", 0)), false);
        place(id, tree(node(10120, "Booth19", -1)), false);
        place(id, tree(node(10120, "Booth21", -1)), false);
        place(id, tree(node(10133, "Booth11", -1)), false);
        place(tick().getId(), tree(), false);
        host.getPosition().addY(10);
        place(id, tree(), false);
        host.getPosition().addY(-10);
        schedule.setScheduleId(SCHEDULE + 1);
        place(id, tree(), false);
        assertEquals(tree(first), stand.toProto().getGadget().getCustomGadgetTreeInfo().toByteString());
        assertArrayEquals(tree(first).toByteArray(), data.getFairyTalesShelf(SCHEDULE, 1));
        assertNull(data.getFairyTalesShelf(SCHEDULE + 1, 1));
        assertEquals(1, data.getWatcherInfoMap().get(12032303).getCurProgress());
    }

    private int balance() { return data.getFairyTalesCoins(SCHEDULE).getOrDefault(176, 0); }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3})
    void singleThenFivePreserveOrderInventoryCoinsAndReload(int area) throws Exception {
        visit(area);
        remaining(current(), 30, 30, 30);
        data.addFairyTalesCoins(SCHEDULE, 176, 30);
        data.setFairyTalesToyWishes(SCHEDULE, Map.of(374744, 1));
        var expected = new HashMap<Integer, Integer>();
        int[] left = {30, 30, 30};
        for (int count : new int[] {1, 5}) {
            var rsp = draw(area, count);
            assertEquals(0, field(rsp, 4));
            var ids = (List<?>) field(rsp, 3);
            assertEquals(count, ids.size());
            for (Object id : ids) {
                assertEquals(area, 1 + Math.floorDiv((int) id - 374740, 13));
                expected.merge((int) id, 1, Integer::sum);
            }
            expected.forEach((id, amount) ->
                    assertEquals(amount, host.getInventory().getItemById(id).getCount()));
            left[area - 1] -= count;
            int coins = count == 1 ? 25 : 0;
            assertEquals(coins, balance());
            var coin = parse("hat-rewards-4.8.pb", "IDKGJLBDMNO", message(2107).toByteArray());
            var entry = (Message) ((List<?>) field(coin, 2)).get(0);
            assertEquals(176, field(entry, 1));
            assertEquals(coins, field(entry, 2));
            var detail = toy(child(message(29870), 11).toByteArray());
            remaining(detail, left);
            assertEquals(expected.size(), ((List<?>) field(detail, 8)).size());
            assertEquals(20465, host.sent.get(host.sent.size() - 1).getOpcode());
        }
        data = mapper.fromDocument(PlayerActivityData.class, mapper.toDocument(data));
        host.activities.getPlayerActivityDataMap().put(2032, data);
        remaining(current(), left);
        assertEquals(Map.of(374744, 1), data.getFairyTalesToyWishes(SCHEDULE));
        assertEquals(expected.keySet(), data.getFairyTalesDrawnToys(SCHEDULE));
        assertEquals(0, balance());
        assertEquals(6, data.getWatcherInfoMap().get(12032051).getCurProgress());
        assertEquals(6, data.getWatcherInfoMap().get(12032301 + 3 * (area - 1)).getCurProgress());
        assertFalse(data.getWatcherInfoMap().containsKey(12032303 + 3 * (area - 1)));
        flushWrites();
        assertTrue(saves.stream().anyMatch(GameItem.class::isInstance));
        assertTrue(saves.stream().anyMatch(PlayerActivityData.class::isInstance));
    }

    @Test
    void invalidOrUnaffordableRequestsNeverSpendOrGrantAnything() throws Exception {
        visit(1);
        data.addFairyTalesCoins(SCHEDULE, 176, 24);
        for (var reply : List.of(draw(1, 5), draw(1, 0), draw(1, 2), draw(2, 1), draw(9, 1),
                route(new byte[] {8, 1, 8, 1, 112, 1}), route(new byte[] {8, -128}))) {
            assertNotEquals(0, field(reply, 4));
            assertTrue(((List<?>) field(reply, 3)).isEmpty());
        }
        host.getPosition().addX(10);
        assertNotEquals(0, field(draw(1, 1), 4));
        host.getPosition().addX(-10);
        host.getInventory().createInventoryTab(ItemType.ITEM_FURNITURE, new MaterialInventoryTab(0));
        assertEquals(617, field(draw(1, 1), 4));
        assertEquals(24, balance());
        assertTrue(host.getInventory().getItems().isEmpty());
        assertTrue(data.getFairyTalesDraws(SCHEDULE).isEmpty());
        flushWrites();
        assertTrue(saves.isEmpty());
    }

    @Test
    void noCurrencyStillShowsAllUnlockedAllowancesAndHonorsDayGates() throws Exception {
        day(1);
        remaining(current(), 30, 0, 0);
        day(4);
        remaining(current(), 30, 30, 0);
        day(6);
        remaining(current(), 30, 30, 30);
        visit(3);
        assertEquals(609, field(draw(3, 1), 4));
        data.addFairyTalesCoins(SCHEDULE, 176, 5);
        day(4);
        assertNotEquals(0, field(draw(3, 1), 4));
        day(6);
        schedule.setCloseTime(new Date(1));
        assertNotEquals(0, field(draw(3, 1), 4));
        assertEquals(5, balance());
        flushWrites();
        assertTrue(saves.isEmpty());
    }

    @Test
    void competingDrawsCannotSpendTheLastFiveCoinsTwice() throws Exception {
        visit(1);
        data.addFairyTalesCoins(SCHEDULE, 176, 5);
        var pool = Executors.newFixedThreadPool(8);
        try {
            var start = new CyclicBarrier(8);
            var attempts = new ArrayList<Future<Message>>();
            for (int i = 0; i < 8; i++) {
                attempts.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    var packet = FairyTalesToyDraw48.draw(host, 1, 1);
                    return parse(SCHEMA, "CLGBHFOOGOH", packet.getData());
                }));
            }
            int successful = 0;
            for (var attempt : attempts) {
                var reply = attempt.get(10, TimeUnit.SECONDS);
                if (field(reply, 4).equals(0)) successful++;
                else assertEquals(609, field(reply, 4));
            }
            assertEquals(1, successful);
            assertEquals(0, balance());
            assertEquals(1, host.getInventory().getItems().values().stream().mapToInt(GameItem::getCount).sum());
            remaining(current(), 29, 30, 30);
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void hardLimitPerAreaAndIndependentCumulativeRewards() throws Exception {
        data.addFairyTalesCoins(SCHEDULE, 176, 500);
        for (int area = 1; area <= 3; area++) {
            visit(area);
            for (int i = 0; i < 5; i++) assertEquals(0, field(draw(area, 5), 4));
            assertEquals(0, field(draw(area, 1), 4));
            int coins = balance();
            assertNotEquals(0, field(draw(area, 5), 4));
            assertEquals(coins, balance());
            for (int i = 0; i < 4; i++) assertEquals(0, field(draw(area, 1), 4));
            assertNotEquals(0, field(draw(area, 1), 4));
            assertEquals(500 - 150 * area, balance());
            assertTrue(data.getWatcherInfoMap().get(12032302 + 3 * (area - 1)).isFinished());
            if (area == 1) data.getWatcherInfoMap().get(12032051).setTakenReward(true);
        }
        remaining(current(), 0, 0, 0);
        assertEquals(90, host.getInventory().getItems().values().stream().mapToInt(GameItem::getCount).sum());
        assertTrue(data.getWatcherInfoMap().get(12032051).isTakenReward());
        assertEquals(15, data.getWatcherInfoMap().get(12032051).getCurProgress());
        assertTrue(data.getWatcherInfoMap().get(12032050).isFinished());
        assertTrue(data.getWatcherInfoMap().get(12032055).isFinished());
        schedule.setScheduleId(SCHEDULE + 1);
        remaining(current(), 30, 30, 30);
        assertTrue(data.getFairyTalesCoins(SCHEDULE + 1).isEmpty());
        assertTrue(data.getFairyTalesDrawnToys(SCHEDULE + 1).isEmpty());
        assertFalse(data.getWatcherInfoMap().get(12032051).isTakenReward());
        assertFalse(data.getWatcherInfoMap().get(12032051).isFinished());
        assertNotEquals(0, field(draw(3, 1), 4));
    }
}
