package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.GadgetData;
import emu.grasscutter.data.excels.scene.SceneData;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.activity.condition.ActivityConditionExecutor;
import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.proto.MotionStateOuterClass.MotionState;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PhotographSceneTest extends FairyTalesGiftBoxFixture {
    private static final int CAMERA = 70290325;
    private static final int TARGET = 70290346;
    private static GadgetData camera;
    private static GadgetData target;
    private GadgetData originalTarget;
    private GadgetData originalCamera;
    private final ActivityConfigItem photo = new ActivityConfigItem();
    private Map<Integer, ActivityConfigItem> configurations;
    private ActivityConfigItem originalSchedule;
    private boolean unlocked = true;

    @BeforeAll static void loadCamera() throws Exception {
        var rows = JsonParser.parseString(Files.readString(
                Path.of("resources/ExcelBinOutput/GadgetExcelConfigData.json"))).getAsJsonArray();
        for (var row : rows) {
            if (row.getAsJsonObject().get("id").getAsInt() == CAMERA) {
                camera = new Gson().fromJson(row, GadgetData.class);
            } else if (row.getAsJsonObject().get("id").getAsInt() == TARGET) {
                target = new Gson().fromJson(row, GadgetData.class);
            }
        }
        assertNotNull(camera);
        assertNotNull(target);
    }

    @BeforeEach @SuppressWarnings("unchecked")
    void setupPhoto() throws Exception {
        originalTarget = GameData.getGadgetDataMap().put(TARGET, target);
        originalCamera = GameData.getGadgetDataMap().put(CAMERA, camera);
        var map = ActivityManager.class.getDeclaredField("activityConfigItemMap");
        map.setAccessible(true);
        configurations = (Map<Integer, ActivityConfigItem>) map.get(null);
        photo.setActivityId(5201);
        photo.setActivityType(2603);
        photo.setScheduleId(5201001);
        photo.setBeginTime(schedule.getBeginTime());
        photo.setOpenTime(schedule.getOpenTime());
        photo.setEndTime(schedule.getEndTime());
        photo.setCloseTime(schedule.getCloseTime());
        var handler = new DefaultActivityHandler();
        handler.setActivityConfigItem(photo);
        photo.setActivityHandler(handler);
        originalSchedule = configurations.put(5201, photo);
        set(host.activities, BasePlayerManager.class, "player", host);
        set(host.activities, ActivityManager.class, "playerActivityDataMap",
                Map.of(5201, PlayerActivityData.of().activityId(5201).uid(host.getUid())
                        .player(host).watcherInfoMap(new HashMap<>()).build()));
        set(host.activities, ActivityManager.class, "conditionExecutor", new ActivityConditionExecutor() {
            public boolean meetsCondition(int id) { return unlocked; }
            public List<Integer> getMeetActivitiesConditions(List<Integer> ids) { return List.of(); }
        });
        set(scene, Scene.class, "sceneData", new Gson().fromJson("{\"id\":3}", SceneData.class));
        set(scene, Scene.class, "fairyTalesGiftBoxes", null);
        host.setSceneId(3);
        var ctor = PhotographScene48.class.getDeclaredConstructor(Scene.class);
        ctor.setAccessible(true);
        set(scene, Scene.class, "photograph", ctor.newInstance(scene));
        host.getPosition().set(PhotographActivity48.spots().get(7).marker().getCenter());
        host.sent.clear();
    }

    @AfterEach void restorePhoto() {
        if (originalTarget == null) GameData.getGadgetDataMap().remove(TARGET);
        else GameData.getGadgetDataMap().put(TARGET, originalTarget);
        if (originalCamera == null) GameData.getGadgetDataMap().remove(CAMERA);
        else GameData.getGadgetDataMap().put(CAMERA, originalCamera);
        if (originalSchedule == null) configurations.remove(5201);
        else configurations.put(5201, originalSchedule);
    }

    private PhotographScene48.Worktop nearby() {
        scene.onTick();
        var tops = scene.getEntities().values().stream().filter(PhotographScene48.Worktop.class::isInstance).toList();
        assertTrue(tops.size() <= 1);
        return tops.isEmpty() ? null : (PhotographScene48.Worktop) tops.get(0);
    }

    private void select(int entity, int option, boolean success) throws Exception {
        host.sent.clear();
        var req = UnknownFieldSet.newBuilder().mergeVarintField(12, entity).mergeVarintField(10, option).build();
        router.handle(session, 25393, new byte[0], req.toByteArray());
        var rsp = message(1747);
        assertEquals(entity, number(rsp, 7));
        assertEquals(option, number(rsp, 11));
        assertEquals(success, number(rsp, 9) == 0);
        if (!success) assertEquals(1, host.sent.size());
    }

    @ParameterizedTest
    @CsvSource({
        "29,133001245,245001,78201", "30,133405114,114001,78202", "31,133002159,159001,78203",
        "32,133402029,29001,78204", "33,133106471,471001,78205", "34,133403799,799001,78206",
        "35,133102282,282001,78207", "36,133404796,796001,78208", "37,133213543,543001,78209",
        "38,133403800,800001,78210", "39,133303672,672001,78211", "40,133403801,801001,78212",
        "41,133306002,2001,78213", "42,133412209,209001,78214"
    })
    void markedLocationHasOneWorktopAndStartsItsOwnGallery(int id, int group, int config, int gallery)
            throws Exception {
        var spot = PhotographActivity48.spots().get(id - 29);
        host.getPosition().set(spot.marker().getCenter()).addX(2);
        var top = nearby();
        assertNotNull(top);
        assertSame(top, nearby());
        var entity = child(message(21014), 8);
        assertEquals(top.getId(), number(entity, 2));
        var gadget = child(entity, 13);
        assertEquals(CAMERA, number(gadget, 1));
        assertEquals(group, number(gadget, 2));
        assertEquals(config, number(gadget, 3));
        assertEquals(1, number(gadget, 10));
        var packed = child(gadget, 14).getField(1).getLengthDelimitedList().get(0).newCodedInput();
        assertEquals(190, packed.readUInt32());
        assertTrue(packed.isAtEnd());

        host.sent.clear();
        var interact = UnknownFieldSet.newBuilder().mergeVarintField(7, CAMERA)
                .mergeVarintField(8, top.getId()).mergeVarintField(9, 1).build();
        router.handle(session, 1214, new byte[0], interact.toByteArray());
        assertEquals(0, number(message(20442), 10));
        assertEquals(1, host.sent.size());
        select(top.getId(), 190, true);
        assertEquals(gallery, number(message(29611), 14));
        assertEquals(id, scene.getPhotograph().activeSpot());
        assertAllPinsVisible();
        select(top.getId(), 190, true);
        assertEquals(1, host.sent.size(), "duplicate selection must not start a second gallery");
        interrupt(gallery);
        assertEquals(0, scene.getPhotograph().activeSpot());
        assertEquals(gallery, number(message(988), 15));
        assertEquals(2, number(message(988), 12));
        assertAllPinsVisible();
        assertSame(top, nearby());
        select(top.getId(), 190, true);
        assertEquals(gallery, number(message(29611), 14));
        assertAllPinsVisible();
        host.sent.clear();
        host.getPosition().addX(21);
        nearby();
        assertEquals(gallery, number(message(988), 15));
        assertEquals(0, scene.getPhotograph().activeSpot());
        assertEquals(5, number(message(988), 12));
        assertAllPinsVisible();
        host.getPosition().addX(51);
        assertNull(nearby());
        assertTrue(host.activities.getPlayerActivityDataMap().get(5201).getWatcherInfoMap().isEmpty());
    }

    private void assertAllPinsVisible() throws Exception {
        var markers = message(23384).getField(9).getLengthDelimitedList();
        assertEquals(14, markers.size());
        var ids = new HashSet<Long>();
        for (var row : markers) {
            var marker = UnknownFieldSet.parseFrom(row);
            assertEquals(1, number(marker, 7), "An inactive photo pin is invisible in the 4.8 client");
            assertTrue(ids.add(number(marker, 14)));
        }
        for (var spot : PhotographActivity48.spots()) {
            assertTrue(ids.contains((long) spot.marker().getBundleId()));
        }
    }

    private void interrupt(int... galleries) throws Exception {
        host.sent.clear();
        var req = UnknownFieldSet.newBuilder();
        for (int gallery : galleries) req.mergeVarintField(7, gallery);
        router.handle(session, 28126, new byte[0], req.build().toByteArray());
    }

    @Test void canExitAndImmediatelyRestartLastPhotoAtTheSameWorktop() throws Exception {
        var last = PhotographActivity48.spots().get(13);
        host.getPosition().set(last.marker().getCenter());
        var top = nearby();
        for (int i = 0; i < 3; i++) {
            select(top.getId(), 190, true);
            assertEquals(78214, number(message(29611), 14));
            interrupt(78214);
            assertEquals(0, scene.getPhotograph().activeSpot());
            assertEquals(78214, number(message(988), 15));
            assertAllPinsVisible();
            assertSame(top, nearby());
        }
    }

    @Test void exitRequiresTheCurrentGalleryAndIsIdempotent() throws Exception {
        var top = nearby();
        select(top.getId(), 190, true);
        interrupt(78214);
        assertTrue(host.sent.isEmpty());
        interrupt();
        assertTrue(host.sent.isEmpty());
        interrupt(78208, 78208);
        assertTrue(host.sent.isEmpty());
        assertEquals(36, scene.getPhotograph().activeSpot());
        interrupt(78208);
        assertEquals(0, scene.getPhotograph().activeSpot());
        interrupt(78208);
        assertTrue(host.sent.isEmpty());
        assertTrue(host.activities.getPlayerActivityDataMap().get(5201).getWatcherInfoMap().isEmpty());
    }

    private void view(int pos, boolean accepted) throws Exception {
        host.sent.clear();
        var req = UnknownFieldSet.newBuilder().mergeVarintField(13, pos).build();
        router.handle(session, 21751, new byte[0], req.toByteArray());
        var response = message(26089);
        assertEquals(pos, number(response, 14));
        assertEquals(accepted, number(response, 9) == 0);
    }

    @Test void firstViewRefreshesNavigationAndOnlyTheViewedCard() throws Exception {
        unlocked = false;
        view(36, false);
        assertEquals(1, host.sent.size());
        unlocked = true;
        view(28, false);
        view(36, true);
        assertEquals(3, host.sent.size());
        assertAllPinsVisible();
        var info = host.activities.getInfoProtoByActivityId(5201);
        for (var row : info.getPhotoInfo().getPhotoPosDataListList()) {
            assertEquals(row.getPosId() == 36, row.getIsView());
        }
        view(36, true);
        assertEquals(1, host.sent.size());
        photo.setScheduleId(5201002);
        assertFalse(host.activities.getInfoProtoByActivityId(5201).getPhotoInfo().getPhotoPosDataList(7).getIsView());
        assertTrue(host.activities.getPlayerActivityDataMap().get(5201).getWatcherInfoMap().isEmpty());
    }

    @Test void rejectedInteractionsAndClosedSchedulesCannotStartAGallery() throws Exception {
        unlocked = false;
        assertNull(nearby());
        unlocked = true;
        var top = nearby();
        select(top.getId(), 191, false);
        host.getPosition().addX(7);
        select(top.getId(), 190, false);
        host.getPosition().addX(-7);
        photo.setScheduleId(5201002);
        select(top.getId(), 190, false);
        assertNotSame(top, nearby());
        photo.setCloseTime(new Date(1));
        assertNull(nearby());
        assertEquals(0, scene.getPhotograph().activeSpot());
    }

    @Test void fixedPivotDoesNotFollowPlayersOnOtherFloors() throws Exception {
        var first = nearby();
        host.getPosition().setY(410);
        avatar.setMotionState(MotionState.MOTION_STATE_STANDBY);
        assertSame(first, nearby());
        assertEquals(439.988f, first.getPosition().getY(), 0.001f);
        select(first.getId(), 190, false);
        assertTrue(targets().isEmpty());
    }

    private List<EntityGadget> targets() {
        return scene.getEntities().values().stream().filter(EntityGadget.class::isInstance)
                .map(EntityGadget.class::cast).filter(g -> g.getGadgetId() == TARGET).toList();
    }

    @ParameterizedTest
    @CsvSource({
        "29,3", "30,3", "31,3", "32,1", "33,2", "34,2", "35,2",
        "36,2", "37,1", "38,2", "39,2", "40,3", "41,3", "42,1"
    })
    void cameraGetsEveryRequiredTargetBeforeGalleryAndRecreatesThemOnRetry(int id, int count)
            throws Exception {
        var spot = PhotographActivity48.spots().get(id - 29);
        host.getPosition().set(spot.marker().getCenter());
        var top = nearby();
        assertTrue(targets().isEmpty());
        Set<Integer> used = new HashSet<>();
        for (int round = 0; round < 2; round++) {
            select(top.getId(), 190, true);
            var points = targets();
            assertEquals(count, points.size());
            var sent = host.sent.stream().map(p -> p.getOpcode()).toList();
            assertTrue(sent.indexOf(21014) >= 0 && sent.indexOf(21014) < sent.indexOf(29611));
            assertEquals(spot.galleryId(), number(message(29611), 14));
            assertEquals(201, number(message(25589), 6));
            assertFalse(message(20351).hasField(15));
            var configs = new HashSet<Integer>();
            for (var row : message(21014).getField(8).getLengthDelimitedList()) {
                var entity = UnknownFieldSet.parseFrom(row);
                int entityId = (int) number(entity, 2);
                assertTrue(used.add(entityId));
                var gadget = child(entity, 13);
                assertEquals(TARGET, number(gadget, 1));
                assertEquals(spot.groupId(), number(gadget, 2));
                assertEquals(0, number(gadget, 10));
                assertTrue(configs.add((int) number(gadget, 3)));
                var point = (EntityGadget) scene.getEntityById(entityId);
                assertTrue(points.contains(point));
                assertTrue(point.getPosition().computeDistance(top.getPosition()) > 20);
                assertTrue(points.stream().allMatch(other -> other == point
                        || point.getPosition().computeDistance(other.getPosition()) > 2));
            }
            assertEquals(count, configs.size());
            for (int j = 1; j <= count; j++) assertTrue(configs.contains(spot.configId() + j));
            assertSame(top, nearby());
            assertEquals(id, scene.getPhotograph().activeSpot());
            select(top.getId(), 190, true);
            assertEquals(1, host.sent.size());
            assertTrue(targets().containsAll(points));
            if (round == 0) interrupt(spot.galleryId());
            else {
                host.sent.clear();
                host.getPosition().addX(21);
                assertSame(top, nearby());
            }
            assertEquals(0, scene.getPhotograph().activeSpot());
            assertTrue(targets().isEmpty());
            assertEquals(0, number(message(25589), 6));
            var options = message(20351).getField(15).getLengthDelimitedList().get(0).newCodedInput();
            assertEquals(190, options.readUInt32());
            var gone = message(8439).getField(6).getLengthDelimitedList().get(0).newCodedInput();
            var removed = new HashSet<Integer>();
            while (!gone.isAtEnd()) removed.add(gone.readUInt32());
            assertEquals(count, removed.size());
            for (var point : points) assertTrue(removed.contains(point.getId()));
        }
    }

    @Test void transferringWhileTakingPhotosRemovesTargetsAndCamera() throws Exception {
        var top = nearby();
        select(top.getId(), 190, true);
        assertEquals(2, targets().size());
        scene.removePlayer(host);
        assertTrue(targets().isEmpty());
        assertEquals(0, scene.getPhotograph().activeSpot());
        assertFalse(scene.getEntities().containsKey(top.getId()));
    }

    @Test void missingTargetDataRejectsStartWithoutLeavingPartialState() throws Exception {
        var top = nearby();
        GameData.getGadgetDataMap().remove(TARGET);
        select(top.getId(), 190, false);
        assertEquals(0, scene.getPhotograph().activeSpot());
        assertTrue(targets().isEmpty());
        GameData.getGadgetDataMap().put(TARGET, target);
        select(top.getId(), 190, true);
        assertEquals(2, targets().size());
    }

    @Test void respectsExistingSceneGroupsAndLoadState() throws Exception {
        groups.put(133404796, allocate(SceneGroupInstance.class));
        assertNull(nearby());
        groups.clear();
        host.setSceneLoadState(Player.SceneLoadState.LOADING);
        assertNull(nearby());
        host.setSceneLoadState(Player.SceneLoadState.LOADED);
        assertNotNull(nearby());
        groups.put(133404796, allocate(SceneGroupInstance.class));
        assertNull(nearby());
    }
}
