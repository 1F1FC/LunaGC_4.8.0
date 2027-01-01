package io.grasscutter.protocol48;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.*;
import emu.grasscutter.data.excels.activity.*;
import emu.grasscutter.data.excels.quest.QuestData;
import emu.grasscutter.data.server.ActivityCondGroup;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.activity.condition.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.quest.*;
import emu.grasscutter.game.quest.enums.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.net.packet.PacketHandler;
import emu.grasscutter.server.game.GameServerPacketHandler;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.recv.HandlerGetActivityInfoReq;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import sun.misc.Unsafe;

class PhotographUnlockProtocolTest {
    private static final Gson JSON=new Gson();
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    private static final Descriptors.FileDescriptor NAVIGATION;
    static {
        try(var input=PhotographUnlockProtocolTest.class.getResourceAsStream("/protocol48/widgets-score-photo-4.8.pb")) {
            NATIVE=Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(input),
                    new Descriptors.FileDescriptor[0]);
            try (var navigation = PhotographUnlockProtocolTest.class.getResourceAsStream("/protocol48/photo-navigation-v55-4.8.pb")) {
                NAVIGATION = Descriptors.FileDescriptor.buildFrom(DescriptorProtos.FileDescriptorProto.parseFrom(navigation),
                        new Descriptors.FileDescriptor[0]);
            }
            var field=Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);MEMORY=(Unsafe)field.get(null);
        } catch(Exception exception){throw new ExceptionInInitializerError(exception);}
    }
    public static class TestHandler extends DefaultActivityHandler {
        @Override protected void triggerCondEvents(Player player) {}
    }
    public static class TestPlayer extends Player {
        QuestManager quests;
        ActivityManager activities;
        List<BasePacket> packets;
        @Override public QuestManager getQuestManager(){return quests;}
        @Override public ActivityManager getActivityManager(){return activities;}
        @Override public void sendPacket(BasePacket packet){packets.add(packet);}
    }
    public static class TestSession extends GameSession {
        TestPlayer owner;
        TestSession() { super(null); }
        @Override public Player getPlayer() { return owner; }
        @Override public SessionState getState() { return SessionState.ACTIVE; }
        @Override public void send(BasePacket packet) { owner.sendPacket(packet); }
    }
    private boolean originalQuesting;
    private TestPlayer player;
    private PlayerActivityData data;
    private ActivityConfigItem config;
    private Map<Integer,ActivityConfigItem> configs,oldConfigs;
    private Map<Integer,ActivityCondGroup> oldGroups;
    private Map<Integer,ActivityCondExcelConfigData> oldConditions;
    private Map<Integer,ActivityData> oldActivities;
    private Map<Integer,QuestData> oldQuests;
    private BasicActivityConditionExecutor conditions;

    private static void set(Object target,Class<?> owner,String name,Object value)throws Exception{
        var field=owner.getDeclaredField(name);field.setAccessible(true);field.set(target,value);
    }
    @SuppressWarnings("unchecked")
    @BeforeEach void setup()throws Exception{
        assertNotNull(Grasscutter.getConfig());
        originalQuesting = GAME_OPTIONS.questing.enabled;
        GAME_OPTIONS.questing.enabled = true;
        var field=ActivityManager.class.getDeclaredField("activityConfigItemMap");field.setAccessible(true);
        configs=(Map<Integer,ActivityConfigItem>)field.get(null);oldConfigs=new HashMap<>(configs);configs.clear();
        oldGroups=new HashMap<>(GameData.getActivityCondGroupMap());
        oldConditions=new HashMap<>(GameData.getActivityCondExcelConfigDataMap());
        oldActivities=new HashMap<>(GameData.getActivityDataMap());
        oldQuests=new HashMap<>(GameData.getQuestDataMap());
        try(var input=getClass().getResourceAsStream("/proto48/activity-cond-groups-v49.json")){
            for(var group:JSON.fromJson(new InputStreamReader(input,StandardCharsets.UTF_8),ActivityCondGroup[].class))
                GameData.getActivityCondGroupMap().put(group.getCondGroupId(),group);
        }
        for(var row:JsonParser.parseString(Files.readString(Path.of("resources/ExcelBinOutput/NewActivityCondExcelConfigData.json"))).getAsJsonArray()){
            int id=row.getAsJsonObject().get("condId").getAsInt();
            if(id<5201001||id>5201009)continue;
            var condition=JSON.fromJson(row,ActivityCondExcelConfigData.class);condition.onLoad();
            GameData.getActivityCondExcelConfigDataMap().put(id,condition);
        }
        var metadata=JSON.fromJson("{\"activityId\":5201,\"activityType\":\"NEW_ACTIVITY_PHOTO\",\"condGroupId\":[520101]}",ActivityData.class);
        GameData.getActivityDataMap().put(5201,metadata);
        config=new ActivityConfigItem();config.setActivityId(5201);config.setActivityType(2603);config.setScheduleId(5201001);
        config.setBeginTime(new Date(1546272000000L));config.setOpenTime(config.getBeginTime());
        config.setEndTime(new Date(4132483199000L));config.setCloseTime(config.getEndTime());config.setMeetCondList(List.of());
        var handler=new TestHandler();handler.setActivityConfigItem(config);handler.setActivityData(metadata);
        config.setActivityHandler(handler);configs.put(5201,config);
        player=(TestPlayer)MEMORY.allocateInstance(TestPlayer.class);player.packets=new ArrayList<>();
        player.quests=new QuestManager(player);
        data=PlayerActivityData.of().uid(3333).activityId(5201).player(player).watcherInfoMap(new HashMap<>()).build();
        var dataMap=new HashMap<Integer,PlayerActivityData>();dataMap.put(5201,data);
        conditions=new BasicActivityConditionExecutor(configs,GameData.getActivityCondExcelConfigDataMap(),
                PlayerActivityDataMappingBuilder.buildPlayerActivityDataByActivityCondId(dataMap),
                AllActivityConditionBuilder.buildActivityConditions());
        player.activities=(ActivityManager)MEMORY.allocateInstance(ActivityManager.class);
        set(player.activities,BasePlayerManager.class,"player",player);
        set(player.activities,ActivityManager.class,"playerActivityDataMap",dataMap);
        set(player.activities,ActivityManager.class,"conditionExecutor",conditions);
    }
    @AfterEach void restore(){
        GAME_OPTIONS.questing.enabled = originalQuesting;
        configs.clear();configs.putAll(oldConfigs);
        GameData.getActivityCondGroupMap().clear();GameData.getActivityCondGroupMap().putAll(oldGroups);
        GameData.getActivityCondExcelConfigDataMap().clear();GameData.getActivityCondExcelConfigDataMap().putAll(oldConditions);
        GameData.getActivityDataMap().clear();GameData.getActivityDataMap().putAll(oldActivities);
        GameData.getQuestDataMap().clear();GameData.getQuestDataMap().putAll(oldQuests);
    }
    private void finished(int id)throws Exception{
        var quest=(GameQuest)MEMORY.allocateInstance(GameQuest.class);quest.setState(QuestState.QUEST_STATE_FINISHED);
        int mainId=id/100;
        GameData.getQuestDataMap().put(id,JSON.fromJson("{\"subId\":"+id+",\"mainId\":"+mainId+"}",QuestData.class));
        var main=new GameMainQuest();set(main,GameMainQuest.class,"childQuests",Map.of(id,quest));
        player.quests.getMainQuests().put(mainId,main);
    }
    private static Object field(Message message,int tag){return message.getField(message.getDescriptorForType().findFieldByNumber(tag));}
    private Message info()throws Exception{
        return DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("PPEILGPDKBG"),
                Protocol48.outbound("ActivityInfo",player.activities.getInfoProtoByActivityId(5201).toByteArray()));
    }
    private void query(int... activityIds) throws Exception {
        var session = (TestSession) MEMORY.allocateInstance(TestSession.class);
        session.owner = player;
        var router = (GameServerPacketHandler) MEMORY.allocateInstance(GameServerPacketHandler.class);
        set(router, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerGetActivityInfoReq.class);
        var request = DynamicMessage.newBuilder(NAVIGATION.findMessageTypeByName("CAKPJOLBPPN"));
        for (int activityId : activityIds) {
            request.addRepeatedField(request.getDescriptorForType().findFieldByNumber(14), activityId);
        }
        router.handle(session, 23697, new byte[0], request.build().toByteArray());
    }
    private List<?> bundles() throws Exception {
        var packet = player.packets.stream().filter(p -> p.getClass().getSimpleName().equals("PacketGroupLinkAllNotify"))
                .reduce((a, b) -> b).orElseThrow();
        var wire = Protocol48.outbound(packet);
        assertNotNull(wire);
        assertEquals(23384, wire.getOpcode());
        var message = DynamicMessage.parseFrom(NAVIGATION.findMessageTypeByName("JDBGCCHNKFN"), wire.getData());
        assertTrue(message.getUnknownFields().asMap().isEmpty());
        return (List<?>) field(message, 9);
    }
    @Test void missingPrerequisitesRemainLockedAndAreNotMarkedCompleted()throws Exception{
        assertFalse(conditions.meetsCondition(5201001));assertFalse(conditions.meetsCondition(5201008));
        info();assertTrue(player.quests.getMainQuests().isEmpty());
    }
    @Test void theEventQuestIsRequiredAfterItsStoryPrerequisite()throws Exception{
        finished(39604);assertTrue(conditions.meetsCondition(5201008));assertFalse(conditions.meetsCondition(5201001));
        finished(7451401);for(int id=5201001;id<=5201009;id++)assertTrue(conditions.meetsCondition(id));
    }
    @Test void completedPrerequisitesUnlockAllFourteenNativePhotoPositions()throws Exception{
        finished(39604);finished(7451401);var info=info();
        assertTrue(((List<?>)field(info,14)).containsAll(List.of(5201001,5201007,5201008)));
        var detail=(Message)field(info,760);var rows=(List<?>)field(detail,10);assertEquals(14,rows.size());
        for(int i=0;i<14;i++){
            var row=(Message)rows.get(i);assertEquals(29+i,field(row,7));assertEquals(true,field(row,12));
            assertTrue(row.getUnknownFields().asMap().isEmpty());
        }
    }
    @Test void missingObjectivesAreShownWithoutResettingAlreadyClaimedRewards() throws Exception {
        GAME_OPTIONS.questing.enabled = false;
        data.getWatcherInfoMap().put(15201008, PlayerActivityData.WatcherInfo.of()
                .watcherId(15201008).curProgress(1).totalProgress(1).isTakenReward(true).build());
        var reply = UnknownFieldSet.parseFrom(Protocol48.outbound("ActivityInfo",
                player.activities.getInfoProtoByActivityId(5201).toByteArray()));
        var rows = reply.getField(9).getLengthDelimitedList();
        assertEquals(14, rows.size());
        var ids = new HashSet<Long>();
        for (var bytes : rows) {
            var row = UnknownFieldSet.parseFrom(bytes);
            long id = row.getField(4).getVarintList().get(0);
            assertTrue(id >= 15201001 && id <= 15201014 && ids.add(id));
            assertEquals(List.of(1L), row.getField(5).getVarintList());
            assertEquals(id == 15201008, row.hasField(11));
            assertEquals(id == 15201008, row.hasField(15));
        }
        assertEquals(1, data.getWatcherInfoMap().size());
    }

    @Test void unfinishedEventDoesNotPublishOpenPhotoPositions()throws Exception{
        finished(39604);var rows=(List<?>)field((Message)field(info(),760),10);
        assertEquals(14,rows.size());for(var row:rows)assertEquals(false,field((Message)row,12));
    }
    @Test void finishingThePrerequisiteRefreshesTheVisibleActivityImmediately()throws Exception{
        finished(39604);finished(7451401);player.activities.onQuestFinished(7451401);
        assertEquals(2,player.packets.size());assertEquals(14,bundles().size());
        var packet=Protocol48.outbound(player.packets.get(1));
        assertNotNull(packet);assertEquals(Protocol48.opcode("ActivityInfoNotify"),packet.getOpcode());
    }
    @Test void viewingTheEventPublishesAllFourteenMapSceneAssociationsBeforeTheDetails() throws Exception {
        finished(39604); finished(7451401);
        query(5201);
        assertEquals(List.of("PacketGroupLinkAllNotify", "PacketGetActivityInfoRsp"),
                player.packets.stream().map(p -> p.getClass().getSimpleName()).toList());
        var bundles = bundles();
        assertEquals(14, bundles.size());
        for (int i = 0; i < bundles.size(); i++) {
            var bundle = (Message) bundles.get(i);
            assertEquals(52010101 + (i / 2) * 100 + i % 2, field(bundle, 14));
            assertEquals(3, field(bundle, 13), "The native map button returns scene 0 when this bundle is absent");
            assertEquals(20, field(bundle, 3), "Use the original 4.8 bundle's hint radius");
            assertTrue(bundle.getUnknownFields().asMap().isEmpty());
        }
    }
    private List<?> queriedPositions() throws Exception {
        var response = Protocol48.outbound(player.packets.get(player.packets.size() - 1));
        assertEquals(3006, response.getOpcode());
        var activity = UnknownFieldSet.parseFrom(response.getData()).getField(1).getLengthDelimitedList().get(0);
        var info = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName("PPEILGPDKBG"), activity);
        return (List<?>) field((Message) field(info, 760), 10);
    }

    @Test void eachOpenPhotoPointsToTheSameMapCenterInBothNativePackets() throws Exception {
        finished(39604); finished(7451401);
        query(5201);
        var markers = bundles();
        var rows = queriedPositions();
        assertEquals(14, rows.size());
        assertEquals(14, markers.size());
        // Indexed by position ID, not the order of the client preset table.
        float[][] pivots = {
            {1910.743f, 197.367f, -1374.388f}, {1456.615f, 463.538f, 5498.539f},
            {1989.570f, 267.930f, -554.975f}, {3282.045f, 441.299f, 3338.171f},
            {-665.825f, 236.741f, 1987.644f}, {2430.163f, 477.492f, 4692.934f},
            {1791.540f, 229.261f, 786.483f}, {2643.226f, 439.988f, 3914.986f},
            {-3006.444f, 217.596f, -4024.421f}, {2961.119f, 528.896f, 5053.154f},
            {-1082.833f, 283.751f, 3144.095f}, {2153.942f, 447.763f, 4491.641f},
            {-1973.347f, 219.349f, 2557.054f}, {3732.674f, 520.527f, 3031.754f}
        };
        for (int i = 0; i < rows.size(); i++) {
            var row = (Message) rows.get(i);
            var marker = (Message) markers.get(i);
            assertEquals(29 + i, field(row, 7));
            assertEquals(52010101 + (i / 2) * 100 + i % 2, field(marker, 14));
            assertEquals(true, field(marker, 7), "Open pins must be visible before a gallery starts");
            var center = (Message) field(marker, 10);
            for (int axis = 0; axis < 3; axis++) {
                assertEquals(pivots[i][axis], (float) field(center, axis + 1), 0.001f);
            }
            assertEquals(center.toByteString(), ((Message) field(row, 11)).toByteString());
        }
    }

    @Test void sandboxLoginAndPageHaveAllLocationsWithoutWritingQuestsOrChallenges() throws Exception {
        GAME_OPTIONS.questing.enabled = false;
        player.activities.sendActivityNavigation();
        assertEquals(14, bundles().size());
        player.packets.clear();
        query(5201);
        assertEquals(14, bundles().size());
        assertTrue(((List<?>) field(info(), 14)).containsAll(List.of(5201001, 5201007, 5201008)));
        for (var row : queriedPositions()) {
            assertEquals(true, field((Message) row, 12));
            assertFalse(((Message) field((Message) row, 11)).getAllFields().isEmpty());
        }
        assertTrue(player.quests.getMainQuests().isEmpty());
        assertTrue(data.getWatcherInfoMap().isEmpty());
    }

    @Test void sandboxRespectsTheDayAndHidesClosedOrFutureDestinations() throws Exception {
        GAME_OPTIONS.questing.enabled = false;
        config.setBeginTime(new Date(System.currentTimeMillis() - 3600000L));
        config.setOpenTime(config.getBeginTime());
        query(5201);
        assertEquals(List.of(52010101, 52010102), bundleIds());
        var rows = queriedPositions();
        assertEquals(14, rows.size());
        for (int i = 0; i < rows.size(); i++) {
            var row = (Message) rows.get(i);
            assertEquals(i < 2, field(row, 12));
            assertEquals(i < 2, row.hasField(row.getDescriptorForType().findFieldByNumber(11)));
        }
        player.packets.clear();
        config.setCloseTime(new Date(1));
        query(5201);
        assertTrue(bundles().isEmpty());
        for (var value : queriedPositions()) {
            var row = (Message) value;
            assertEquals(false, field(row, 12));
            assertFalse(row.hasField(row.getDescriptorForType().findFieldByNumber(11)));
        }
    }

    @Test void loginNavigationDoesNotRequireThePlayerManagerFieldToBeAssignedYet() throws Exception {
        finished(39604); finished(7451401);
        var manager = player.activities;
        player.activities = null;
        assertDoesNotThrow(manager::sendActivityNavigation);
        assertEquals(14, bundles().size());
        player.activities = manager;
    }
    @Test void viewingTheEventDoesNotAdvertiseLockedLocations() throws Exception {
        finished(39604);
        query(5201);
        assertEquals(List.of("PacketGetActivityInfoRsp"),
                player.packets.stream().map(p -> p.getClass().getSimpleName()).toList());
        assertFalse(conditions.meetsCondition(5201001));
    }
    @Test void theFirstDayOnlyPublishesItsTwoConfiguredLocations() throws Exception {
        config.setBeginTime(new Date(System.currentTimeMillis() - 3600000L));
        config.setOpenTime(config.getBeginTime());
        finished(39604); finished(7451401);
        query(5201);
        assertEquals(List.of(52010101, 52010102), bundles().stream().map(b -> field((Message) b, 14)).toList());
    }
    @Test void closedEventsDoNotRepublishMapLocations() throws Exception {
        finished(39604); finished(7451401);
        config.setCloseTime(new Date(1));
        query(5201);
        assertEquals(1, player.packets.size());
        assertEquals("PacketGetActivityInfoRsp", player.packets.get(0).getClass().getSimpleName());
    }
    @Test void unrelatedActivityQueriesDoNotReplaceTheMapLocationCache() throws Exception {
        finished(39604); finished(7451401);
        query(5200);
        assertEquals(List.of("PacketGetActivityInfoRsp"),
                player.packets.stream().map(p -> p.getClass().getSimpleName()).toList());
    }
    @Test void anAccountWithoutActivityDataDoesNotReceiveLocationBundles() throws Exception {
        finished(39604); finished(7451401);
        player.activities.getPlayerActivityDataMap().remove(5201);
        query(5201);
        assertEquals(List.of("PacketGetActivityInfoRsp"),
                player.packets.stream().map(p -> p.getClass().getSimpleName()).toList());
    }
    @Test void refreshingTheEventDoesNotDuplicateLocationsOrCompleteItsChallenges() throws Exception {
        finished(39604); finished(7451401);
        query(5201); query(5201);
        assertEquals(4, player.packets.size());
        assertEquals(14, bundles().size());
        assertEquals(14, bundles().stream().map(b -> field((Message) b, 14)).distinct().count());
        assertTrue(data.getWatcherInfoMap().isEmpty());
    }
    @Test void unrelatedQuestsDoNotSpamActivityUpdates()throws Exception{
        player.activities.onQuestFinished(123456);assertTrue(player.packets.isEmpty());
    }
    @Test void expiredActivitiesDoNotRefreshOnQuestCompletion()throws Exception{
        config.setEndTime(new Date(1));player.activities.onQuestFinished(7451401);assertTrue(player.packets.isEmpty());
    }
    @Test void bothMissingGroupsArePackagedWithTheirCompleteConditionIds(){
        assertEquals(17,GameData.getActivityCondGroupMap().get(520001).getCondIds().size());
        assertEquals(9,GameData.getActivityCondGroupMap().get(520101).getCondIds().size());
    }

    // Both events use the same client-side GroupLink map, replaced by each CMD 23384.
    private ActivityConfigItem fairyTales(int day) {
        player.activities.getPlayerActivityDataMap().remove(5201);
        return fairyTalesWithPhotos(day);
    }

    private ActivityConfigItem fairyTalesWithPhotos(int day) {
        GAME_OPTIONS.questing.enabled = false;
        var fairy = new ActivityConfigItem();
        fairy.setActivityId(2032);
        fairy.setActivityType(4802);
        fairy.setScheduleId(2032001);
        fairy.setBeginTime(new Date(System.currentTimeMillis() - (day - 1L) * 86400000L - 3600000L));
        fairy.setOpenTime(fairy.getBeginTime());
        fairy.setEndTime(config.getEndTime());
        fairy.setCloseTime(fairy.getEndTime());
        var handler = new TestHandler();
        handler.setActivityConfigItem(fairy);
        fairy.setActivityHandler(handler);
        configs.put(2032, fairy);
        player.activities.getPlayerActivityDataMap().put(2032, PlayerActivityData.of()
                .uid(3333).activityId(2032).player(player).activityHandler(handler)
                .watcherInfoMap(new HashMap<>()).build());
        return fairy;
    }

    private List<Integer> bundleIds() throws Exception {
        return bundles().stream().map(b -> (Integer) field((Message) b, 14)).toList();
    }

    private UnknownFieldSet fairyDetail() throws Exception {
        var response = UnknownFieldSet.parseFrom(Protocol48.outbound(player.packets.get(1)).getData());
        var activity = UnknownFieldSet.parseFrom(response.getField(1).getLengthDelimitedList().get(0));
        return UnknownFieldSet.parseFrom(activity.getField(1128).getLengthDelimitedList().get(0));
    }

    @ParameterizedTest
    @CsvSource({"1,1", "3,1", "4,2", "5,2", "6,3", "10,3"})
    void everyOpenToyAreaHasItsOwnActivatedGiftBoxOnTheScene100Map(int day, int count) throws Exception {
        fairyTales(day);
        query(2032);
        var toy = UnknownFieldSet.parseFrom(fairyDetail().getField(9).getLengthDelimitedList().get(0));
        var areas = toy.getField(14).getLengthDelimitedList();
        assertEquals(3, areas.size());
        var snapshot = bundles();
        assertEquals(count * 2, snapshot.size());
        float[][] xz = {{-101.1425f, -842.2789f}, {260.2141f, 210.1136f}, {924.6424f, 783.3832f}};
        for (int i = 0; i < areas.size(); i++) {
            var area = UnknownFieldSet.parseFrom(areas.get(i));
            assertEquals(List.of(i + 1L), area.getField(2).getVarintList());
            assertEquals(i < count, area.getField(13).getVarintList().contains(1L));
            assertFalse(area.hasField(5), "Navigation must not grant toys");
            int id = 20320201 + i;
            var matches = snapshot.stream().map(Message.class::cast)
                    .filter(bundle -> field(bundle, 14).equals(id)).toList();
            assertEquals(i < count ? 1 : 0, matches.size(), "Gift box " + id);
            if (i >= count) continue;
            var marker = matches.get(0);
            assertTrue(marker.getUnknownFields().asMap().isEmpty());
            assertEquals(100, field(marker, 13));
            assertEquals(true, field(marker, 7));
            assertEquals(0, field(marker, 3));
            var center = (Message) field(marker, 10);
            assertEquals(xz[i][0], (float) field(center, 1), 0.5f);
            assertTrue((float) field(center, 2) > 130f);
            assertEquals(xz[i][1], (float) field(center, 3), 0.5f);
        }
    }

    @ParameterizedTest
    @CsvSource({"1,1", "3,1", "4,2", "5,2", "6,3", "10,3"})
    void borealFlurryPublishesOnePointPerOpenLevelBeforeTheDetails(int day, int count) throws Exception {
        fairyTales(day);
        query(2032);
        assertEquals(List.of("PacketGroupLinkAllNotify", "PacketGetActivityInfoRsp"),
                player.packets.stream().map(p -> p.getClass().getSimpleName()).toList());
        var expected = new ArrayList<>(List.of(20320101, 20320102, 20320103).subList(0, count));
        expected.addAll(List.of(20320201, 20320202, 20320203).subList(0, count));
        assertEquals(expected, bundleIds());
        var snapshot = bundles();
        float[][] xz = {{213.4f, -601.7f}, {251.8f, 311.5f}, {953.6f, 636.3f}};
        for (int i = 0; i < count; i++) {
            var bundle = (Message) snapshot.get(i);
            assertTrue(bundle.getUnknownFields().asMap().isEmpty());
            assertEquals(100, field(bundle, 13));
            assertEquals(true, field(bundle, 7), "Point marker, not an area hint");
            assertEquals(0, field(bundle, 3));
            var center = (Message) field(bundle, 10);
            assertEquals(xz[i][0], (float) field(center, 1), 0.5f);
            assertTrue((float) field(center, 2) > 130f);
            assertEquals(xz[i][1], (float) field(center, 3), 0.5f);
        }
        var detail = fairyDetail();
        var levels = detail.getField(1).getLengthDelimitedList();
        assertEquals(3, levels.size());
        for (int i = 0; i < levels.size(); i++) {
            var level = UnknownFieldSet.parseFrom(levels.get(i));
            assertEquals(List.of(i + 1L), level.getField(6).getVarintList());
            assertEquals(i < count, level.getField(5).getVarintList().contains(1L));
            assertFalse(level.hasField(2) || level.hasField(7));
        }
    }

    @Test void loginSendsCurrentAndGiftBoxPointsBeforeThePlayerManagerIsAssigned() throws Exception {
        fairyTales(6);
        var manager = player.activities;
        player.activities = null;
        manager.sendActivityNavigation();
        assertEquals(List.of(20320101, 20320102, 20320103, 20320201, 20320202, 20320203), bundleIds());
    }

    @Test void aLaterPageOpeningUsesTheSameDayAsTheLevelList() throws Exception {
        var fairy = fairyTales(6);
        fairy.setOpenTime(new Date(System.currentTimeMillis() - 3600000L));
        query(2032);
        assertEquals(List.of(20320101, 20320102, 20320103, 20320201, 20320202, 20320203), bundleIds());
    }

    @Test void eitherPageAndPhotoQuestRefreshKeepBothEventsInOneSnapshot() throws Exception {
        fairyTalesWithPhotos(6);
        finished(39604);
        finished(7451401);
        query(2032, 5201, 2032);
        assertEquals(2, player.packets.size());
        var expected = bundleIds();
        assertEquals(20, expected.size());
        assertEquals(20, new HashSet<>(expected).size());
        assertTrue(expected.containsAll(List.of(20320101, 20320102, 20320103,
                20320201, 20320202, 20320203, 52010101, 52010702)));
        for (int id : new int[]{5201, 2032}) {
            player.packets.clear();
            query(id);
            assertEquals(2, player.packets.size());
            assertEquals(expected, bundleIds());
        }
        player.packets.clear();
        player.activities.onQuestFinished(7451401);
        assertEquals(expected, bundleIds());
        player.packets.clear();
        query(5200);
        assertEquals(1, player.packets.size());
    }

    @Test void missingClosedAndQuestGatedFairyTalesDoNotPublishMarkers() throws Exception {
        var fairy = fairyTales(6);
        GAME_OPTIONS.questing.enabled = true;
        query(2032);
        GAME_OPTIONS.questing.enabled = false;
        fairy.setCloseTime(new Date(1));
        query(2032);
        fairy.setCloseTime(fairy.getEndTime());
        fairy.setEndTime(new Date(1));
        query(2032);
        fairy.setEndTime(config.getEndTime());
        player.activities.getPlayerActivityDataMap().remove(2032);
        query(2032);
        assertEquals(4, player.packets.size());
        assertTrue(player.packets.stream().allMatch(p -> p.getClass().getSimpleName().equals("PacketGetActivityInfoRsp")));
    }

    @Test void aNewScheduleReplacesOldGiftBoxesAndRetainsOpenPhotoPoints() throws Exception {
        var fairy = fairyTalesWithPhotos(6);
        finished(39604);
        finished(7451401);
        query(2032);
        assertEquals(20, bundleIds().size());
        fairy.setScheduleId(2032002);
        fairy.setBeginTime(new Date(System.currentTimeMillis() - 3600000L));
        fairy.setOpenTime(fairy.getBeginTime());
        player.packets.clear();
        query(5201);
        var ids = bundleIds();
        assertEquals(16, ids.size());
        assertTrue(ids.containsAll(List.of(52010101, 52010702, 20320101, 20320201)));
        assertTrue(Collections.disjoint(ids, List.of(20320102, 20320103, 20320202, 20320203)));
        fairy.setCloseTime(new Date(1));
        player.packets.clear();
        query(2032);
        assertEquals(14, bundleIds().size());
        assertTrue(bundleIds().stream().allMatch(id -> id / 10000 == 5201));
    }

    @Test void invalidOrFutureSchedulesDoNotPublishFairyTalesLocations() throws Exception {
        var fairy = fairyTales(6);
        fairy.setScheduleId(0);
        query(2032);
        fairy.setScheduleId(2032001);
        fairy.setActivityType(4801);
        query(2032);
        fairy.setActivityType(4802);
        fairy.setOpenTime(new Date(System.currentTimeMillis() + 3600000L));
        query(2032);
        assertEquals(3, player.packets.size());
        assertTrue(player.packets.stream().allMatch(p -> p.getClass().getSimpleName().equals("PacketGetActivityInfoRsp")));
    }

    @Test void closingTheLastVisibleEventClearsStaleMarkersOnlyOnce() throws Exception {
        var fairy = fairyTales(6);
        query(2032);
        assertEquals(6, bundles().size());
        fairy.setCloseTime(new Date(1));
        player.packets.clear();
        query(2032);
        assertTrue(bundles().isEmpty());
        player.packets.clear();
        query(2032);
        assertEquals(1, player.packets.size());
    }
}
