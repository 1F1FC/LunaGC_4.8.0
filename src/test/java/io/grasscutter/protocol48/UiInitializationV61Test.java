package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.game.battlepass.BattlePassManager;
import emu.grasscutter.game.dailytask.DailyCommissionBoard;
import emu.grasscutter.game.drop.DropSystem;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.home.*;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.*;
import emu.grasscutter.game.quest.QuestManager;
import emu.grasscutter.game.shop.ShopSystem;
import emu.grasscutter.game.systems.InventorySystem;
import emu.grasscutter.game.talk.TalkManager;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.DailyTaskInfoOuterClass.DailyTaskInfo;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.scripts.ScriptLoader;
import emu.grasscutter.scripts.data.SceneMonster;
import emu.grasscutter.scripts.data.SceneNPC;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import emu.grasscutter.utils.JsonUtils;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;

class UiInitializationV61Test {
    static final Gson JSON =
            new GsonBuilder()
                    .setExclusionStrategies(
                            new ExclusionStrategy() {
                                @Override
                                public boolean shouldSkipField(FieldAttributes field) {
                                    return field.getAnnotation(dev.morphia.annotations.Transient.class) != null;
                                }

                                @Override
                                public boolean shouldSkipClass(Class<?> type) {
                                    return false;
                                }
                            })
                    .create();
    static final String SCHEMA = "daily-v61-4.8.pb";

    public static class TestPlayer extends Player {
        int saves, rank = 60;
        List<BasePacket> packets = new ArrayList<>();
        TestInventory inventory;
        TestBattlePass battlePass;
        Position position;
        int dailyCount, savedPrimogems;
        Map<PlayerProperty, Integer> values;

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        @Override
        public BattlePassManager getBattlePassManager() {
            return battlePass;
        }

        @Override
        public Position getPosition() {
            return position;
        }

        @Override
        public int getProperty(PlayerProperty prop) {
            return prop == PlayerProperty.PROP_PLAYER_LEGENDARY_DAILY_TASK_NUM
                    ? dailyCount
                    : values.getOrDefault(prop, 0);
        }

        @Override
        public boolean setProperty(PlayerProperty prop, int value) {
            if (prop == PlayerProperty.PROP_PLAYER_LEGENDARY_DAILY_TASK_NUM) dailyCount = value;
            else values.put(prop, value);
            return true;
        }

        @Override
        public int getLevel() {
            return rank;
        }

        @Override
        public void save() {
            savedPrimogems = getPrimogems();
            saves++;
        }

        @Override
        public void sendPacket(BasePacket packet) {
            packets.add(packet);
        }
    }

    public static class TestInventory extends Inventory {
        int grants;
        List<Integer> lastItems;

        TestInventory(Player player) {
            super(player);
        }

        @Override
        public void addItems(Collection<GameItem> items, ActionReason reason) {
            grants++;
            lastItems = items.stream().map(GameItem::getItemId).toList();
            if (reason == ActionReason.DailyTaskScore) super.addItems(items, reason);
        }
    }

    public static class TestBattlePass extends BattlePassManager {
        int completions;

        TestBattlePass() {
            super(null);
        }

        @Override
        public void triggerMission(WatcherTriggerType type, int param, int progress) {
            completions += progress;
        }
    }

    public static class TestScene extends Scene {
        GameEntity npc;

        @Override
        public GameEntity getEntityById(int id) {
            return npc != null && npc.getId() == id ? npc : null;
        }

        TestScene() {
            super(null, null);
        }

        @Override
        public int getId() {
            return 3;
        }
    }

    Map<Integer, DropTableData> drops;
    Map<Integer, DailyTaskData> taskData;
    Map<Integer, DailyTaskLevelData> levels;
    Map<Integer, DailyTaskRewardData> rewards;
    Map<Integer, RewardPreviewData> previews;
    Map<Integer, HomeWorldLevelData> homeLevels;
    Map<Integer, ItemData> itemData;
    TestPlayer player;

    <T extends emu.grasscutter.data.GameResource> void load(
            String file, Class<T> type, Map<Integer, T> map) throws Exception {
        map.clear();
        for (var element :
                JsonParser.parseString(
                                Files.readString(Path.of("resources/ExcelBinOutput/" + file + ".json")))
                        .getAsJsonArray()) {
            var data = JSON.fromJson(element, type);
            data.onLoad();
            map.put(data.getId(), data);
        }
    }

    @BeforeEach
    void setup() throws Exception {
        assertNotNull(emu.grasscutter.Grasscutter.getConfig());
        taskData = new HashMap<>(GameData.getDailyTaskDataMap());
        levels = new HashMap<>(GameData.getDailyTaskLevelDataMap());
        rewards = new HashMap<>(GameData.getDailyTaskRewardDataMap());
        previews = new HashMap<>(GameData.getRewardPreviewDataMap());
        homeLevels = new HashMap<>(GameData.getHomeWorldLevelDataMap());
        itemData = new HashMap<>(GameData.getItemDataMap());
        player = allocate(TestPlayer.class);
        player.setUid(3333);
        player.rank = 60;
        player.values = new EnumMap<>(PlayerProperty.class);
        player.packets = new ArrayList<>();
        set(player, Player.class, "playerProgress", new PlayerProgress());
        player.getPlayerProgress().setDailyTaskCitiesUnlocked(true);
        player.inventory = new TestInventory(player);
        player.battlePass = allocate(TestBattlePass.class);
        player.position = new Position();
    }

    @AfterEach
    void restore() {
        if (drops != null) {
            GameData.getDropTableDataMap().clear();
            GameData.getDropTableDataMap().putAll(drops);
        }
        GameData.getDailyTaskDataMap().clear();
        GameData.getDailyTaskDataMap().putAll(taskData);
        GameData.getDailyTaskLevelDataMap().clear();
        GameData.getDailyTaskLevelDataMap().putAll(levels);
        GameData.getDailyTaskRewardDataMap().clear();
        GameData.getDailyTaskRewardDataMap().putAll(rewards);
        GameData.getRewardPreviewDataMap().clear();
        GameData.getRewardPreviewDataMap().putAll(previews);
        GameData.getHomeWorldLevelDataMap().clear();
        GameData.getHomeWorldLevelDataMap().putAll(homeLevels);
        GameData.getItemDataMap().clear();
        GameData.getItemDataMap().putAll(itemData);
    }

    void resources() throws Exception {
        load("DailyTaskExcelConfigData", DailyTaskData.class, GameData.getDailyTaskDataMap());
        load(
                "DailyTaskLevelExcelConfigData",
                DailyTaskLevelData.class,
                GameData.getDailyTaskLevelDataMap());
        load(
                "DailyTaskRewardExcelConfigData",
                DailyTaskRewardData.class,
                GameData.getDailyTaskRewardDataMap());
        load(
                "RewardPreviewExcelConfigData",
                RewardPreviewData.class,
                GameData.getRewardPreviewDataMap());
        if (ScriptLoader.getEngine() == null) ScriptLoader.init();
        for (var reward : GameData.getRewardPreviewDataMap().values())
            for (var item : reward.getPreviewItems())
                GameData.getItemDataMap()
                        .putIfAbsent(
                                item.getId(),
                                JSON.fromJson(
                                        "{\"id\":" + item.getId() + ",\"itemType\":\"ITEM_VIRTUAL\"}", ItemData.class));
    }

    EntityMonster monster(int group, int config, Position pos) throws Exception {
        var monster = allocate(EntityMonster.class);
        set(monster, GameEntity.class, "scene", allocate(TestScene.class));
        set(monster, EntityMonster.class, "position", pos);
        monster.setMetaMonster(new SceneMonster());
        monster.setGroupId(group);
        monster.setConfigId(config);
        return monster;
    }

    @Test
    void killsUseTheIssuedGroupAndPersistDuplicateProtection() throws Exception {
        resources();
        var board =
                JSON.fromJson(
                        "{\"gameDay\":"
                                + DailyCommissionBoard.day(Instant.now())
                                + ",\"tasks\":[{\"taskId\":10106,\"groupId\":133002318,\"rewardId\":2112,\"finishProgress\":2}]}",
                        DailyCommissionBoard.class);
        board.monsterDied(player, monster(133002318, 1, new Position()));
        board.monsterDied(player, monster(133002318, 1, new Position()));
        board.monsterDied(player, monster(133002319, 2, new Position()));
        board.monsterDied(player, monster(133002318, 2, new Position(1000, 0, 0)));
        assertEquals(1, board.getTasks().get(0).getProgress());
        assertEquals(0, player.inventory.grants);
        board = JSON.fromJson(JSON.toJson(board), DailyCommissionBoard.class);
        board.monsterDied(player, monster(133002318, 1, new Position()));
        board.monsterDied(player, monster(133002318, 2, new Position()));
        board.monsterDied(player, monster(133002318, 2, new Position()));
        assertEquals(2, board.getTasks().get(0).getProgress());
        assertTrue(board.getTasks().get(0).isFinished());
        assertEquals(1, player.inventory.grants);
        assertEquals(1, player.battlePass.completions);
        assertEquals(1, player.dailyCount);
    }

    private static final Set<Integer> SHARDS =
            Set.of(104111, 104121, 104131, 104141, 104151, 104161, 104171);

    private void scoreResources() throws Exception {
        resources();
        drops = new HashMap<>(GameData.getDropTableDataMap());
        for (var row :
                JsonUtils.loadToList(
                        Path.of("resources/Server/DropTableExcelConfigData.json"), DropTableData.class)) {
            if (row.getSourceType() == 29) GameData.getDropTableDataMap().put(row.getId(), row);
        }
        for (var row :
                JsonUtils.loadToList(
                        Path.of("resources/ExcelBinOutput/MaterialExcelConfigData.json"), ItemData.class)) {
            if (SHARDS.contains(row.getId())
                    || Set.of(201, 102, 202, 105, 107004).contains(row.getId())) {
                row.onLoad();
                GameData.getItemDataMap().put(row.getId(), row);
            }
        }
        var server = allocate(GameServer.class);
        set(server, GameServer.class, "dropSystem", new DropSystem(server));
        set(server, GameServer.class, "inventorySystem", new InventorySystem(server));
        var shop = allocate(ShopSystem.class);
        set(shop, ShopSystem.class, "shopChestData", new Int2ObjectOpenHashMap<>());
        set(server, GameServer.class, "shopSystem", shop);
        var session =
                new GameSession(server) {
                    @Override
                    public void send(BasePacket packet) {
                        getPlayer().sendPacket(packet);
                    }
                };
        session.setPlayer(player);
        session.setState(GameSession.SessionState.ACTIVE);
        set(player, Player.class, "teamManager", new TeamManager(player));
        set(player, Player.class, "talkManager", new TalkManager(player));
        set(player, Player.class, "questManager", new QuestManager(player));
        player.setScene(allocate(TestScene.class));
        // Ownerless, pre-existing stacks exercise Inventory.addItems without any database writes.
        var tab = player.inventory.getInventoryTab(ItemType.ITEM_MATERIAL);
        for (var id : SHARDS) tab.onAddItem(new GameItem(id, 1));
    }

    private DailyCommissionBoard board(int rewardId, int finished) throws Exception {
        var tasks = new JsonArray();
        for (int i = 0; i < 4; i++) {
            var task = new JsonObject();
            task.addProperty("finished", i < finished);
            tasks.add(task);
        }
        var saved = new JsonObject();
        saved.addProperty("gameDay", DailyCommissionBoard.day(Instant.now()));
        saved.addProperty("scoreRewardId", rewardId);
        saved.add("tasks", tasks);
        var board = JSON.fromJson(saved, DailyCommissionBoard.class);
        set(player.getPlayerProgress(), PlayerProgress.class, "dailyCommissionBoard", board);
        return board;
    }

    private GameServerPacketHandler handler() throws Exception {
        var handler = allocate(GameServerPacketHandler.class);
        set(handler, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<>());
        handler.registerPacketHandler(HandlerNpcTalkReq.class);
        handler.registerPacketHandler(HandlerDailyTaskRewardReq.class);
        return handler;
    }

    private void talk(GameServerPacketHandler handler, int id, int entity) throws Exception {
        talk(handler, id, entity, 0);
    }

    private void talk(GameServerPacketHandler handler, int id, int entity, int npc) throws Exception {
        int start = player.packets.size();
        var req = message("features-4.8.pb", "HLNCMAGGBIG", 7, entity, 8, id, 13, npc);
        handler.handle(player.getSession(), 4726, new byte[0], req.build().toByteArray());
        var reply =
                player.packets.stream()
                        .skip(start)
                        .filter(PacketNpcTalkRsp.class::isInstance)
                        .findFirst()
                        .orElseThrow();
        var wire = Protocol48.outbound(reply);
        assertEquals(5675, wire.getOpcode());
        assertEquals(id, field(parse("features-4.8.pb", "HPMNJEDHAHL", wire.getData()), 3));
    }

    @Test
    void katheryneTalkAlonePaysOnceAndAcknowledgesALaterRewardRequest() throws Exception {
        scoreResources();
        var handler = handler();
        var talks = GameData.getTalkConfigDataMap();
        var original = new HashMap<>(talks);
        try {
            for (var row :
                    JsonUtils.loadToList(
                            Path.of("resources/ExcelBinOutput/TalkExcelConfigData.json"), TalkConfigData.class)) {
                if (row.getId() >= 2010136 && row.getId() <= 2010142 || row.getId() == 6151201) {
                    row.onLoad();
                    talks.put(row.getId(), row);
                }
            }
            assertEquals(List.of(1512, 2078, 3004, 4019, 5031, 6004), talks.get(2010137).getNpcId());
            int localEntity = 0x37800487;
            var incomplete = board(2012, 3);
            talk(handler, 2010137, localEntity);
            assertFalse(incomplete.isScoreRewardTaken());
            var board = board(2012, 4);
            for (var id : List.of(6151201, 2010136, 2010138, 2010140, 2010141, 2010142)) {
                talk(handler, id, localEntity);
            }
            assertEquals(0, player.inventory.grants);
            assertFalse(board.isScoreRewardTaken());
            talk(handler, 2010137, localEntity);
            assertTrue(board.isScoreRewardTaken());
            assertEquals(20, player.getPrimogems());
            assertEquals(13175, player.getMora());
            assertEquals(500, player.getExp());
            assertEquals(8, SHARDS.stream().mapToInt(player.inventory::getItemCountById).sum());
            assertEquals(20, player.savedPrimogems);
            assertEquals(1, player.saves);
            var hint =
                    Protocol48.outbound(
                            player.packets.stream()
                                    .filter(PacketItemAddHintNotify.class::isInstance)
                                    .findFirst()
                                    .orElseThrow());
            assertEquals(22337, hint.getOpcode());
            var fields = UnknownFieldSet.parseFrom(hint.getData());
            assertEquals(List.of(26L), fields.getField(4).getVarintList());
            var received = new HashMap<Long, Long>();
            for (var raw : fields.getField(7).getLengthDelimitedList()) {
                var item = UnknownFieldSet.parseFrom(raw);
                received.put(
                        item.getField(2).getVarintList().get(0), item.getField(1).getVarintList().get(0));
            }
            assertEquals(5, received.size());
            assertEquals(20L, received.get(201L));
            assertEquals(100L, received.get(105L));
            assertFalse(received.containsKey(107004L));
            var update =
                    player.packets.stream()
                            .filter(PacketDailyTaskDataNotify.class::isInstance)
                            .findFirst()
                            .orElseThrow();
            var state = parse(SCHEMA, "IPHPCMJJIIN", Protocol48.outbound(update).getData());
            assertEquals(true, field(state, 15));
            assertEquals(4, field(state, 9));
            talk(handler, 2010137, localEntity);
            handler.handle(player.getSession(), 5590, new byte[0], new byte[0]);
            var rsp = Protocol48.outbound(player.packets.get(player.packets.size() - 1));
            assertEquals(328, rsp.getOpcode());
            assertEquals(
                    0L,
                    UnknownFieldSet.parseFrom(rsp.getData()).getField(15).getVarintList().stream()
                            .findFirst()
                            .orElse(0L));
            assertEquals(1, player.inventory.grants);
            assertEquals(20, player.getPrimogems());
        } finally {
            talks.clear();
            talks.putAll(original);
        }
    }

    @Test
    void fourIssuedCommissionsCanBeClaimedAtASpawnedKatheryne() throws Exception {
        scoreResources();
        var board = player.getPlayerProgress().getDailyCommissionBoard();
        assertTrue(board.ensure(player, Instant.now()));
        for (var task : board.getTasks()) {
            for (int i = 1; i <= task.getFinishProgress(); i++) {
                board.monsterDied(player, monster(task.getGroupId(), i, player.position));
            }
        }
        assertEquals(4, board.finishedCount());
        assertEquals(4, player.inventory.grants);
        assertFalse(board.isScoreRewardTaken());
        var handler = handler();
        int entityId = 0x03000001;
        var npc = allocate(EntityNPC.class);
        var meta = new SceneNPC();
        set(npc, EntityNPC.class, "metaNpc", meta);
        set(npc, GameEntity.class, "id", entityId);
        npc.setConfigId(1001);
        ((TestScene) player.getScene()).npc = npc;
        var talk = new TalkConfigData();
        talk.setId(2010137);
        talk.setNpcId(List.of(2078));
        talk.onLoad();
        var talks = GameData.getTalkConfigDataMap();
        var previous = talks.put(2010137, talk);
        try {
            meta.npc_id = 123;
            talk(handler, 2010137, 0x37800487, entityId);
            assertFalse(board.isScoreRewardTaken());
            meta.npc_id = 2078;
            talk(handler, 2010137, 0x37800487, entityId);
            assertTrue(board.isScoreRewardTaken());
            assertEquals(5, player.inventory.grants);
            assertEquals(20, player.getPrimogems());
        } finally {
            if (previous == null) talks.remove(2010137);
            else talks.put(2010137, previous);
        }
    }

    @Test
    void explicitRewardRequestPaysTheSavedTierAndRejectsAnIncompleteBoard() throws Exception {
        scoreResources();
        var handler = handler();
        var incomplete = board(2012, 3);
        handler.handle(player.getSession(), 5590, new byte[0], new byte[0]);
        assertFalse(incomplete.isScoreRewardTaken());
        assertEquals(0, player.getPrimogems());
        var reply = Protocol48.outbound(player.packets.get(player.packets.size() - 1));
        assertEquals(328, reply.getOpcode());
        assertNotEquals(
                0L, UnknownFieldSet.parseFrom(reply.getData()).getField(15).getVarintList().get(0));
        for (int tier = 2001; tier <= 2012; tier++) {
            var board = board(tier, 4);
            int before = player.getMora();
            handler.handle(player.getSession(), 5590, new byte[0], new byte[0]);
            assertTrue(board.isScoreRewardTaken(), "tier " + tier);
            assertEquals(20 * (tier - 2000), player.getPrimogems());
            assertEquals(player.getPrimogems(), player.savedPrimogems);
            var preview = GameData.getRewardPreviewDataMap().get(tier).getPreviewItems();
            var mora =
                    Arrays.stream(preview).filter(item -> item.getId() == 202).findFirst().orElseThrow();
            assertEquals(mora.getCount(), player.getMora() - before);
            assertEquals(
                    7 + tier - 2000, SHARDS.stream().mapToInt(player.inventory::getItemCountById).sum());
            assertFalse(board.claimScoreReward(player));
        }
    }

    @Test
    void failedRewardPreparationDoesNotConsumeClaim() throws Exception {
        scoreResources();
        var board = board(2012, 4);
        var tables = GameData.getDropTableDataMap();
        var table = tables.remove(203001500);
        assertFalse(board.claimScoreReward(player));
        assertFalse(board.isScoreRewardTaken());
        tables.put(203001500, table);
        var tab = player.inventory.getInventoryTab(ItemType.ITEM_MATERIAL);
        for (var id : SHARDS) {
            var item = tab.getItemById(id);
            item.setCount(item.getItemData().getInventoryStackLimit());
        }
        assertFalse(board.claimScoreReward(player));
        assertFalse(board.isScoreRewardTaken());
        assertEquals(0, player.saves);
        assertEquals(0, player.getPrimogems());
        for (var id : SHARDS) tab.getItemById(id).setCount(1);
        assertTrue(board.claimScoreReward(player));
        assertEquals(20, player.getPrimogems());
    }

    @Test
    void bonusIsGrantedOnceAcrossRepeatRequestsAndSerialization() throws Exception {
        scoreResources();
        var board =
                JSON.fromJson(
                        "{\"gameDay\":"
                                + DailyCommissionBoard.day(Instant.now())
                                + ",\"scoreRewardId\":2012,\"tasks\":[{\"finished\":true},{\"finished\":true},{\"finished\":true},{\"finished\":true}]}",
                        DailyCommissionBoard.class);
        assertTrue(board.claimScoreReward(player));
        assertFalse(board.claimScoreReward(player));
        board = JSON.fromJson(JSON.toJson(board), DailyCommissionBoard.class);
        assertFalse(board.claimScoreReward(player));
        assertEquals(1, player.inventory.grants);
    }

    @Test
    void mongodbCodecPreservesTheDayKillsAndRewardReceipt() {
        var board =
                JSON.fromJson(
                        "{\"gameDay\":20793,\"scoreRewardTaken\":true,\"tasks\":[{\"taskId\":10106,\"groupId\":133002318,\"rewardId\":2112,\"finishProgress\":6,\"progress\":2,\"killedConfigs\":[1,2]}]}",
                        DailyCommissionBoard.class);
        try (var mongo =
                com.mongodb.client.MongoClients.create(
                        "mongodb://127.0.0.1:1/?serverSelectionTimeoutMS=1")) {
            var mapper =
                    dev.morphia.Morphia.createDatastore(
                                    mongo,
                                    "daily_codec_v61",
                                    dev.morphia.mapping.MapperOptions.builder().storeEmpties(true).build())
                            .getMapper();
            mapper.map(DailyCommissionBoard.class, DailyCommissionBoard.Task.class);
            var restored = mapper.fromDocument(DailyCommissionBoard.class, mapper.toDocument(board));
            assertEquals(20793, restored.getGameDay());
            assertTrue(restored.isScoreRewardTaken());
            assertEquals(Set.of(1, 2), restored.getTasks().get(0).getKilledConfigs());
            assertEquals(2112, restored.getTasks().get(0).getRewardId());
        }
    }

    @Test
    void commissionFieldsMatchTheNativeConfigLookupAndCounters() throws Exception {
        var info =
                DailyTaskInfo.newBuilder()
                        .setDailyTaskId(10106)
                        .setRewardId(2112)
                        .setProgress(2)
                        .setFinishProgress(6)
                        .setIsFinished(true)
                        .build();
        var nativeInfo =
                parse(SCHEMA, "LIINDPHHHJF", Protocol48.outbound("DailyTaskInfo", info.toByteArray()));
        assertEquals(10106, field(nativeInfo, 2)); // native +0x2c feeds DailyTask Excel lookup
        // DLJIHKFILLP is also the reward ID in TakePlayerLevelRewardRsp and BattlePassRewardTag.
        assertEquals(2112, field(nativeInfo, 9));
        assertEquals(6, field(nativeInfo, 10));
        assertEquals(2, field(nativeInfo, 11));
        assertEquals(true, field(nativeInfo, 13));
        assertTrue(nativeInfo.getUnknownFields().asMap().isEmpty());
    }

    @Test
    void mapAndProgressPacketsUseTheSamePreviewAndKillTarget() throws Exception {
        resources();
        player.getPlayerProgress().setDailyTaskFilterCity(1);
        var board = player.getPlayerProgress().getDailyCommissionBoard();
        board.sync(player);
        var packet = Protocol48.outbound(player.packets.get(2));
        var world = parse(SCHEMA, "MKJFFEIBMIN", packet.getData());
        var tasks = (List<?>) field(world, 13);
        assertEquals(4, tasks.size());
        for (var entry : tasks) {
            var info = (DynamicMessage) entry;
            int id = (int) field(info, 2);
            var config = GameData.getDailyTaskDataMap().get(id);
            assertEquals(config.getFinishProgress(), field(info, 10));
            assertEquals(2112, field(info, 9));
            assertEquals(0, field(info, 11));
        }

        var task =
                board.getTasks().stream().filter(t -> t.getTaskId() == 10106).findFirst().orElseThrow();
        var expected = List.of(201, 102, 202, 105, 104012, 104013);
        var preview = GameData.getRewardPreviewDataMap().get(task.getRewardId());
        assertEquals(
                expected, Arrays.stream(preview.getPreviewItems()).map(item -> item.getId()).toList());
        for (int kills = 1; kills <= 6; kills++) {
            player.packets.clear();
            board.monsterDied(player, monster(task.getGroupId(), 318000 + kills, new Position()));
            var delta = Protocol48.outbound(player.packets.get(0));
            assertEquals(331, delta.getOpcode());
            var info = (DynamicMessage) field(parse(SCHEMA, "HPPBHCEKAFO", delta.getData()), 1);
            assertEquals(10106, field(info, 2));
            assertEquals(2112, field(info, 9));
            assertEquals(6, field(info, 10));
            assertEquals(kills, field(info, 11));
            assertEquals(kills == 6, field(info, 13));
            assertEquals(kills == 6 ? 1 : 0, player.inventory.grants);
        }
        assertEquals(expected, player.inventory.lastItems);
    }

    @Test
    void everyRegionKeepsFourDistinctVisibleTitlesAndGroupsAcrossRanksAndResets() throws Exception {
        resources();
        // Read the labels independently. Two "Evil Expanding" rows have different hashes.
        var titles = new HashMap<Integer, String>();
        try (var reader = Files.newBufferedReader(Path.of("resources/TextMap/TextMapCHS.json"))) {
            var text = JsonParser.parseReader(reader).getAsJsonObject();
            for (var row :
                    JsonParser.parseString(
                                    Files.readString(
                                            Path.of("resources/ExcelBinOutput/DailyTaskExcelConfigData.json")))
                            .getAsJsonArray()) {
                var obj = row.getAsJsonObject();
                if (!obj.has("titleTextMapHash")) continue;
                var name = text.get(obj.get("titleTextMapHash").getAsString());
                if (name != null) titles.put(obj.get("id").getAsInt(), name.getAsString());
            }
        }
        assertNotNull(titles.get(10200));
        assertEquals(titles.get(10200), titles.get(10201));
        var regionalTitles = new HashMap<Integer, Set<String>>();
        for (var data : GameData.getDailyTaskDataMap().values()) {
            if (data.getCityId() >= 1
                    && data.getCityId() <= 5
                    && DailyCommissionBoard.supportedPosition(data).isPresent()) {
                regionalTitles
                        .computeIfAbsent(data.getCityId(), ignored -> new HashSet<>())
                        .add(titles.get(data.getId()));
            }
        }
        for (int city = 0; city <= 5; city++) {
            player.getPlayerProgress().setDailyTaskFilterCity(city);
            var board = new DailyCommissionBoard();
            for (int rank = 12; rank <= 60; rank++) {
                player.rank = rank;
                var now = Instant.parse("2026-12-01T03:00:00Z").plus(java.time.Duration.ofDays(rank));
                assertTrue(board.ensure(player, now));
                if (city != 0) assertEquals(city, board.getCityId());
                var labels = new HashSet<String>();
                var groups = new HashSet<Integer>();
                int local = 0;
                for (var task : board.getTasks()) {
                    var data = GameData.getDailyTaskDataMap().get(task.getTaskId());
                    assertTrue(DailyCommissionBoard.supportedPosition(data).isPresent());
                    if (data.getCityId() == board.getCityId()) local++;
                    assertNotNull(titles.get(task.getTaskId()));
                    assertTrue(labels.add(titles.get(task.getTaskId())), titles.get(task.getTaskId()));
                    assertTrue(groups.add(task.getGroupId()));
                    assertEquals(data.getFinishProgress(), task.getFinishProgress());
                    var drops = GameData.getDailyTaskRewardDataMap().get(data.getTaskRewardId()).getDropVec();
                    assertEquals(drops.get((rank - 1) / 5).getPreviewRewardId(), task.getRewardId());
                }
                assertEquals(4, labels.size());
                assertEquals(Math.min(4, regionalTitles.get(board.getCityId()).size()), local);
                assertFalse(board.ensure(player, now));
            }
        }
    }

    @Test
    void sameDayRepairKeepsCompletedAndStartedTasksAndOnlyReplacesIdleDuplicates() throws Exception {
        resources();
        var now = Instant.now();
        var board =
                JSON.fromJson(
                        "{\"gameDay\":"
                                + DailyCommissionBoard.day(now)
                                + ",\"cityId\":1,\"scoreRewardId\":2011,\"tasks\":["
                                + "{\"taskId\":10200,\"groupId\":133003478,\"rewardId\":2111,\"finishProgress\":5},"
                                + "{\"taskId\":10201,\"groupId\":133003479,\"rewardId\":2111,\"finishProgress\":5,\"progress\":1,\"killedConfigs\":[479001]},"
                                + "{\"taskId\":10500,\"groupId\":133004253,\"rewardId\":2111,\"finishProgress\":1,\"progress\":1,\"finished\":true},"
                                + "{\"taskId\":10502,\"groupId\":133001295,\"rewardId\":2111,\"finishProgress\":1}]}",
                        DailyCommissionBoard.class);
        player.getPlayerProgress().setDailyTaskFilterCity(3);
        var started = board.getTasks().get(1);
        var completed = board.getTasks().get(2);
        assertTrue(board.ensure(player, now));
        assertEquals(1, board.getCityId());
        assertSame(started, board.getTasks().get(1));
        assertSame(completed, board.getTasks().get(2));
        assertEquals(Set.of(479001), started.getKilledConfigs());
        assertEquals(1, board.finishedCount());
        assertEquals(2011, board.getScoreRewardId());
        assertTrue(board.getTasks().stream().allMatch(task -> task.getRewardId() == 2111));
        assertEquals(
                Set.of(10106, 10107, 10201, 10500),
                new HashSet<>(
                        board.getTasks().stream().map(DailyCommissionBoard.Task::getTaskId).toList()));
        var restored = JSON.fromJson(JSON.toJson(board), DailyCommissionBoard.class);
        assertFalse(restored.ensure(player, now));
        assertEquals(1, player.saves);
        assertEquals(0, player.inventory.grants);
    }

    @Test
    void sameNameTasksWithExistingProgressSurviveUntilReset() throws Exception {
        resources();
        var now = Instant.now();
        var board =
                JSON.fromJson(
                        "{\"gameDay\":"
                                + DailyCommissionBoard.day(now)
                                + ",\"cityId\":1,\"scoreRewardId\":2012,\"tasks\":["
                                + "{\"taskId\":10200,\"groupId\":133003478,\"progress\":1},"
                                + "{\"taskId\":10201,\"groupId\":133003479,\"killedConfigs\":[479001]},"
                                + "{\"taskId\":10500,\"groupId\":133004253,\"finished\":true},"
                                + "{\"taskId\":10502,\"groupId\":133001295,\"finished\":true}]}",
                        DailyCommissionBoard.class);
        var saved = JSON.toJson(board);
        assertFalse(board.ensure(player, now));
        assertEquals(saved, JSON.toJson(board));
        assertEquals(0, player.saves);
        assertTrue(board.ensure(player, now.plusSeconds(86400)));
        assertEquals(4, board.getTasks().size());
        assertEquals(0, board.finishedCount());
        assertEquals(0, player.inventory.grants);
    }

    @Test
    void fourDifferentIdsWithTheSameTitleCannotConsumeTodaysBoard() throws Exception {
        resources();
        GameData.getDailyTaskDataMap().values().removeIf(t -> t.getId() < 10200 || t.getId() > 10203);
        var board = new DailyCommissionBoard();
        assertFalse(board.ensure(player, Instant.now()));
        assertTrue(board.getTasks().isEmpty());
        assertEquals(0, player.saves);
    }

    @Test
    void dailyInitializationIncludesTheBoardAndBonusState() throws Exception {
        var board =
                JSON.fromJson(
                        "{\"cityId\":2,\"scoreRewardId\":2012,\"scoreRewardTaken\":true,\"tasks\":[{\"taskId\":10106,\"finished\":true}]}",
                        DailyCommissionBoard.class);
        var wire = Protocol48.outbound(new PacketDailyTaskDataNotify(board));
        assertEquals(8221, wire.getOpcode());
        var m = parse(SCHEMA, "IPHPCMJJIIN", wire.getData());
        assertEquals(2012, field(m, 12));
        assertEquals(1, field(m, 9));
        assertEquals(true, field(m, 15));
        wire = Protocol48.outbound(new PacketWorldOwnerDailyTaskNotify(board));
        assertEquals(28867, wire.getOpcode());
        m = parse(SCHEMA, "MKJFFEIBMIN", wire.getData());
        assertEquals(2, field(m, 11));
        assertEquals(1, field(m, 14));
        assertEquals(1, ((List<?>) field(m, 13)).size());
    }

    @Test
    void attendanceLimitPreventsTheObservedWindowsDivideByZero() throws Exception {
        resources();
        var board = player.getPlayerProgress().getDailyCommissionBoard();
        board.sync(player);
        assertInstanceOf(PacketDailyTaskAttendanceNotify.class, player.packets.get(0));
        var wire = Protocol48.outbound(player.packets.get(0));
        assertEquals(2971, wire.getOpcode());
        var attendance = parse("daily-attendance-v62-4.8.pb", "BCJJEAAODOG", wire.getData());
        int limit = (Integer) field(attendance, 12);
        // Windows e291636: limit / four-reward quota; e29164c: points / that result.
        // Before v62, no 2971 packet initializes limit, leaving it at zero.
        assertEquals(4000, limit);
        assertTrue(limit / 4 > 0);
        assertDoesNotThrow(() -> assertEquals(0, 0 / (limit / 4)));
        assertTrue(attendance.getUnknownFields().asMap().isEmpty());
        assertEquals(0, field(attendance, 8)); // No unearned encounter progress.
        assertEquals(0, field(attendance, 13));
        assertEquals(4, board.getTasks().size());
        assertEquals(3, player.packets.size());
        assertInstanceOf(PacketDailyTaskDataNotify.class, player.packets.get(1));
        assertInstanceOf(PacketWorldOwnerDailyTaskNotify.class, player.packets.get(2));
    }

    @Test
    void missingCommissionResourcesStillInitializeTheSharedProgressBar() throws Exception {
        resources();
        GameData.getDailyTaskDataMap().clear();
        var board = player.getPlayerProgress().getDailyCommissionBoard();
        board.sync(player);
        assertEquals(1, player.packets.size());
        assertInstanceOf(PacketDailyTaskAttendanceNotify.class, player.packets.get(0));
        assertEquals(0, board.getGameDay());
        assertEquals(0, player.saves);
    }

    @Test
    void unlockingCitiesInitializesAttendanceBeforeTheRegionUi() throws Exception {
        resources();
        DailyTaskUnlock52.send(player);
        assertInstanceOf(PacketDailyTaskAttendanceNotify.class, player.packets.get(0));
        assertInstanceOf(PacketDailyTaskUnlockedCitiesNotify.class, player.packets.get(3));
        var ids =
                player.getPlayerProgress().getDailyCommissionBoard().getTasks().stream()
                        .map(DailyCommissionBoard.Task::getTaskId)
                        .toList();
        player.packets.clear();
        DailyTaskUnlock52.send(player);
        assertInstanceOf(PacketDailyTaskAttendanceNotify.class, player.packets.get(0));
        assertEquals(
                ids,
                player.getPlayerProgress().getDailyCommissionBoard().getTasks().stream()
                        .map(DailyCommissionBoard.Task::getTaskId)
                        .toList());
        assertEquals(1, player.saves);
    }

    @Test
    void gameDayChangesAtFourInShanghai() {
        var before = Instant.parse("2026-12-05T19:59:59Z");
        assertEquals(
                DailyCommissionBoard.day(before) + 1, DailyCommissionBoard.day(before.plusSeconds(1)));
        assertEquals(
                DailyCommissionBoard.day(before), DailyCommissionBoard.day(before.minusSeconds(3600)));
    }

    @Test
    void sameDayRelogKeepsAllFourIdsAndDoesNotSaveAgain() throws Exception {
        resources();
        var board = player.getPlayerProgress().getDailyCommissionBoard();
        var now = Instant.now();
        assertTrue(board.ensure(player, now));
        assertEquals(4, board.getTasks().size());
        assertEquals(1, player.saves);
        var ids = board.getTasks().stream().map(DailyCommissionBoard.Task::getTaskId).toList();
        var restored = JSON.fromJson(JSON.toJson(board), DailyCommissionBoard.class);
        player.getPlayerProgress().setDailyTaskFilterCity(2);
        assertFalse(restored.ensure(player, now));
        assertEquals(
                ids, restored.getTasks().stream().map(DailyCommissionBoard.Task::getTaskId).toList());
        assertEquals(1, player.saves);
        assertTrue(restored.ensure(player, now.plusSeconds(86400)));
        assertEquals(2, restored.getCityId());
    }

    @Test
    void incompleteResourcePoolDoesNotConsumeTheDailyQuota() throws Exception {
        resources();
        GameData.getDailyTaskDataMap().clear();
        var board = player.getPlayerProgress().getDailyCommissionBoard();
        assertFalse(board.ensure(player, Instant.now()));
        assertEquals(0, board.getGameDay());
        assertEquals(0, player.saves);
    }

    @Test
    void rankBelowTwelveGetsNoBoardAndCannotClaimTheBonus() throws Exception {
        player.rank = 11;
        var board = player.getPlayerProgress().getDailyCommissionBoard();
        assertFalse(board.ensure(player, Instant.now()));
        assertFalse(board.claimScoreReward(player));
        assertEquals(0, player.saves);
    }

    @Test
    void bonusCannotBeClaimedBeforeCompletingFourTasks() {
        var board =
                JSON.fromJson(
                        "{\"gameDay\":" + DailyCommissionBoard.day(Instant.now()) + ",\"scoreRewardId\":2012}",
                        DailyCommissionBoard.class);
        assertFalse(board.claimScoreReward(player));
        assertFalse(board.isScoreRewardTaken());
    }

    @Test
    void oldPlayerProgressGetsAnEmptyBoardWithoutLosingExistingFlags() {
        var progress =
                JSON.fromJson(
                        "{\"dailyTaskCitiesUnlocked\":true,\"dailyTaskFilterCity\":3}", PlayerProgress.class);
        assertTrue(progress.getDailyCommissionBoard().getTasks().isEmpty());
        assertEquals(3, progress.getDailyTaskFilterCity());
        assertTrue(progress.isDailyTaskCitiesUnlocked());
    }

    @Test
    void levelTenUnlocksExistingOutdoorBlocksWithoutReplacingFurniture() throws Exception {
        load(
                "HomeworldLevelExcelConfigData",
                HomeWorldLevelData.class,
                GameData.getHomeWorldLevelDataMap());
        var home = GameHome.of().level(10).build();
        var scene = HomeSceneItem.of().sceneId(2001).blockItems(new HashMap<>()).build();
        for (int i = 1; i <= 4; i++)
            scene.getBlockItems().put(i, HomeBlockItem.of().blockId(i).unlocked(false).build());
        var original = scene.getBlockItems().get(2);
        home.unlockEligibleBlocks(scene);
        assertTrue(scene.getBlockItems().values().stream().allMatch(HomeBlockItem::isUnlocked));
        assertSame(original, scene.getBlockItems().get(2));
    }

    @Test
    void indoorDefaultRoomsBecomeEditableAtLowTrustRank() {
        var home = GameHome.of().level(1).build();
        var scene =
                HomeSceneItem.of()
                        .sceneId(2203)
                        .blockItems(
                                Map.of(
                                        1,
                                        HomeBlockItem.of().blockId(1).build(),
                                        7,
                                        HomeBlockItem.of().blockId(7).build()))
                        .build();
        home.unlockEligibleBlocks(scene);
        assertTrue(scene.getBlockItems().values().stream().allMatch(HomeBlockItem::isUnlocked));
    }
}
