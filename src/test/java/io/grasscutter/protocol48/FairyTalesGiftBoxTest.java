package io.grasscutter.protocol48;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;
import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.GadgetData;
import emu.grasscutter.data.excels.avatar.AvatarData;
import emu.grasscutter.data.excels.scene.SceneData;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.managers.blossom.BlossomManager;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.PacketHandler;
import emu.grasscutter.net.proto.MotionStateOuterClass.MotionState;
import emu.grasscutter.scripts.SceneScriptManager;
import emu.grasscutter.server.game.GameServerPacketHandler;
import emu.grasscutter.server.scheduler.ServerTaskScheduler;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

abstract class FairyTalesGiftBoxFixture {
    static final Map<Integer, GadgetData> machines = new HashMap<>();
    static GameServerPacketHandler router;
    private static final Gson JSON = new Gson();

    // Exercise Scene.onTick and removePlayer, without starting Lua workers, sockets or a database.
    static class Room extends BorealFlurryV135Test.Room {
        @Override public void checkSpawns() {}
        @Override public void checkNpcGroup() {}
        @Override protected void checkPlayerRespawn() {}
    }

    private final Map<Integer, GadgetData> originals = new HashMap<>();
    final Map<Integer, SceneGroupInstance> groups = new HashMap<>();
    final ActivityConfigItem schedule = new ActivityConfigItem();
    private Map<Integer, ActivityConfigItem> configs;
    private ActivityConfigItem previous;
    private boolean questing;
    Room scene;
    BorealFlurryV135Test.Host host;
    BorealFlurryV135Test.Session session;
    EntityAvatar avatar;

    @BeforeAll
    static void init() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        var rows = JsonParser.parseString(Files.readString(
                Path.of("resources/ExcelBinOutput/GadgetExcelConfigData.json"))).getAsJsonArray();
        for (var row : rows) {
            int id = row.getAsJsonObject().get("id").getAsInt();
            if (Set.of(70291201, 70291206, 70291207, 70294009, 70294010, 70294011).contains(id))
                machines.put(id, JSON.fromJson(row, GadgetData.class));
        }
        assertEquals(6, machines.size());
        router = new GameServerPacketHandler(PacketHandler.class);
    }

    BorealFlurryV135Test.Host createHost() {
        return new BorealFlurryV135Test.Host();
    }

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setup() throws Exception {
        questing = GAME_OPTIONS.questing.enabled;
        GAME_OPTIONS.questing.enabled = false;
        machines.forEach((id, row) -> originals.put(id, GameData.getGadgetDataMap().put(id.intValue(), row)));
        var field = ActivityManager.class.getDeclaredField("activityConfigItemMap");
        field.setAccessible(true);
        configs = (Map<Integer, ActivityConfigItem>) field.get(null);
        schedule.setActivityId(2032);
        schedule.setActivityType(4802);
        schedule.setScheduleId(2032001);
        day(8);
        schedule.setEndTime(new Date(System.currentTimeMillis() + 86400000L));
        schedule.setCloseTime(schedule.getEndTime());
        previous = configs.put(2032, schedule);

        host = createHost();
        host.setUid(3333);
        session = new BorealFlurryV135Test.Session(host);
        host.activities = allocate(ActivityManager.class);
        set(host.activities, ActivityManager.class, "playerActivityDataMap", Map.of(2032, new SavedActivityV64()));
        var world = allocate(World.class);
        set(world, World.class, "host", host);
        set(world, World.class, "entity", allocate(EntityWorld.class));
        host.setWorld(world);
        scene = allocate(Room.class);
        scene.setDontDestroyWhenEmpty(true);
        set(scene, Scene.class, "world", world);
        set(scene, Scene.class, "sceneData", JSON.fromJson("{\"id\":100}", SceneData.class));
        set(scene, Scene.class, "players", new ArrayList<>(List.of(host)));
        set(scene, Scene.class, "entities", new HashMap<Integer, GameEntity>());
        set(scene, Scene.class, "weaponEntities", new HashMap<Integer, GameEntity>());
        set(scene, Scene.class, "finishedLoading", true);
        set(scene, Scene.class, "scheduler", new ServerTaskScheduler());
        set(scene, Scene.class, "blossomManager", new BlossomManager(scene));
        var scripts = allocate(BorealFlurryV135Test.Scripts.class);
        set(scripts, SceneScriptManager.class, "sceneGroupsInstances", groups);
        set(scripts, SceneScriptManager.class, "regions", new HashMap<>());
        set(scene, Scene.class, "scriptManager", scripts);
        var ctor = FairyTalesGiftBoxes48.class.getDeclaredConstructor(Scene.class);
        ctor.setAccessible(true);
        set(scene, Scene.class, "fairyTalesGiftBoxes", ctor.newInstance(scene));
        host.setScene(scene);
        host.setSceneId(100);
        host.setSceneLoadState(Player.SceneLoadState.LOADED);
        host.teams.setEntity(allocate(EntityTeam.class));
        var character = new Avatar();
        set(character, Avatar.class, "owner", host);
        set(character, Avatar.class, "avatarData", new AvatarData());
        avatar = new EntityAvatar(scene, character);
        avatar.setMotionState(MotionState.MOTION_STATE_STANDBY);
        host.teams.getActiveTeam().add(avatar);
        scene.getEntities().put(avatar.getId(), avatar);
        host.getPosition().set(-101.1425f, 507.4056f, -842.2789f);
    }

    void day(int day) {
        schedule.setBeginTime(new Date(System.currentTimeMillis() - (day - 1L) * 86400000L - 3600000L));
        schedule.setOpenTime(schedule.getBeginTime());
    }

    @AfterEach
    void restore() {
        originals.forEach((id, row) -> {
            if (row == null) GameData.getGadgetDataMap().remove(id.intValue());
            else GameData.getGadgetDataMap().put(id.intValue(), row);
        });
        GAME_OPTIONS.questing.enabled = questing;
        if (previous == null) configs.remove(2032);
        else configs.put(2032, previous);
    }

    EntityGadget tick() {
        scene.onTick();
        var boxes = scene.getEntities().values().stream()
                .filter(FairyTalesGiftBoxes48.Box.class::isInstance).toList();
        assertTrue(boxes.size() <= 1);
        return boxes.isEmpty() ? null : (EntityGadget) boxes.get(0);
    }

    EntityGadget shelf() {
        var stands = scene.getEntities().values().stream()
                .filter(FairyTalesGiftBoxes48.Fixture.class::isInstance)
                .filter(e -> !(e instanceof FairyTalesGiftBoxes48.Box)).toList();
        assertTrue(stands.size() <= 1);
        return stands.isEmpty() ? null : (EntityGadget) stands.get(0);
    }

    static long number(UnknownFieldSet fields, int tag) {
        return fields.getField(tag).getVarintList().stream().findFirst().orElse(0L);
    }

    static UnknownFieldSet child(UnknownFieldSet fields, int tag) throws Exception {
        var values = fields.getField(tag).getLengthDelimitedList();
        assertEquals(1, values.size());
        return UnknownFieldSet.parseFrom(values.get(0));
    }

    UnknownFieldSet message(int opcode) throws Exception {
        var matches = host.sent.stream().filter(p -> p.getOpcode() == opcode).toList();
        assertEquals(1, matches.size());
        return UnknownFieldSet.parseFrom(matches.get(0).getData());
    }

}

class FairyTalesGiftBoxTest extends FairyTalesGiftBoxFixture {
    private void interact(int entity, int gadget, int op, boolean success) throws Exception {
        host.sent.clear();
        var request = UnknownFieldSet.newBuilder().mergeVarintField(7, gadget)
                .mergeVarintField(8, entity).mergeVarintField(9, op).build();
        router.handle(session, 1214, new byte[0], request.toByteArray());
        assertEquals(1, host.sent.size());
        var rsp = message(20442);
        assertEquals(success, number(rsp, 10) == 0);
        if (success) {
            assertEquals(entity, number(rsp, 3));
            assertEquals(gadget, number(rsp, 1));
            assertEquals(op, number(rsp, 6));
        }
    }

    @ParameterizedTest
    @CsvSource({
        "1,1,70291201,610003030,-101.1425,507.4056,-842.2789,262.0441",
        "2,4,70291206,610001089,260.2141,436.8836,210.1136,138.6547",
        "3,6,70291207,610001090,924.6424,239.0284,783.3832,182.7978"
    })
    void sceneUsesTheActivatedMarkersAndInteractiveMachines(
            int area, int unlock, int gadget, int group, float x, float y, float z, float yaw) throws Exception {
        var marker = new Position(x, y, z);
        host.getPosition().set(marker).addX(2);
        day(unlock - 1);
        assertNull(tick());
        day(unlock);
        var box = tick();
        assertNotNull(box);
        assertSame(box, tick());
        assertTrue(box.isInteractEnabled());
        assertEquals("SceneObj_Stages_Property_Ani_Prop_FairyTalesCapsuleToys_0" + area,
                box.getGadgetData().getJsonName());
        assertEquals(0, marker.computeDistance(box.getPosition()), 0.01);
        var stand = shelf();
        assertNotNull(stand);
        assertSame(stand, shelf());
        assertEquals("SceneObj_FairyBook_Common_Prop_Thing_FairyTalesCapsuleToys_Base_0" + area,
                stand.getGadgetData().getJsonName());
        assertEquals(70294008 + area, stand.getGadgetId());
        assertEquals(group, stand.getGroupId());
        assertNotEquals(box.getConfigId(), stand.getConfigId());
        assertEquals(y, stand.getPosition().getY());
        double distance = marker.computeDistance(stand.getPosition());
        assertTrue(distance > 4 && distance < 7);
        var entries = message(21014).getField(8).getLengthDelimitedList();
        assertEquals(2, entries.size());
        var entity = UnknownFieldSet.parseFrom(entries.get(0));
        var standEntity = UnknownFieldSet.parseFrom(entries.get(1));
        var standInfo = child(standEntity, 13);
        assertEquals(stand.getId(), number(standEntity, 2));
        assertEquals(stand.getGadgetId(), number(standInfo, 1));
        assertEquals(1, number(standInfo, 10));
        assertTrue(child(standInfo, 60).asMap().isEmpty());
        var rotation = child(child(entity, 4), 2);
        assertEquals(yaw, Float.intBitsToFloat(rotation.getField(2).getFixed32List().get(0)));
        var standRot = child(child(standEntity, 4), 2);
        assertEquals(stand.getRotation().getY(), Float.intBitsToFloat(standRot.getField(2).getFixed32List().get(0)));
        assertEquals(box.getId(), number(entity, 2));
        var info = child(entity, 13);
        assertEquals(gadget, number(info, 1));
        assertEquals(group, number(info, 2));
        assertTrue(number(info, 3) > 0);
        assertEquals(1, number(info, 10));
        var position = child(child(entity, 4), 1);
        assertEquals(x, Float.intBitsToFloat(position.getField(1).getFixed32List().get(0)));
        assertEquals(y, Float.intBitsToFloat(position.getField(2).getFixed32List().get(0)));
        assertEquals(z, Float.intBitsToFloat(position.getField(3).getFixed32List().get(0)));
        interact(box.getId(), gadget, 1, true);
        interact(box.getId(), gadget, 0, true);
        assertSame(box, tick());
        host.getPosition().set(stand.getPosition());
        interact(stand.getId(), stand.getGadgetId(), 1, true);
        interact(stand.getId(), stand.getGadgetId(), 0, true);
        assertSame(box, tick());
        assertSame(stand, shelf());
        scene.removePlayer(host);
        assertTrue(scene.getEntities().isEmpty());
    }

    @Test
    void travelRemovesStaleBoxesAndReentryDoesNotDuplicate() throws Exception {
        var first = tick();
        var oldShelf = shelf();
        host.getPosition().addX(60);
        assertSame(first, tick());
        host.getPosition().addX(20);
        assertNull(tick());
        assertEquals(1, host.sent.stream().filter(p -> p.getOpcode() == 8439).count());
        assertNull(shelf());
        assertFalse(scene.isInScene(oldShelf));
        host.getPosition().addX(-80);
        var next = tick();
        assertNotEquals(first.getId(), next.getId());
        interact(first.getId(), first.getGadgetId(), 1, false);
        host.getPosition().set(266.2f, 436.9195f, 205.4f);
        assertEquals(70291206, tick().getGadgetId());
        assertFalse(scene.isInScene(next));
        assertEquals(70294010, shelf().getGadgetId());
        assertEquals(3, scene.getEntities().size());
    }

    @Test
    void movingBetweenFloorsDoesNotMoveOrReplaceTheMachineOrShelf() {
        var marker = host.activities.getOpenGiftBoxes().get(2);
        host.getPosition().set(marker.center()).addX(1).addY(30);
        avatar.setMotionState(MotionState.MOTION_STATE_FLY);
        var before = tick();
        assertTrue(marker.center().equal3d(before.getPosition()));
        var stand = shelf();
        host.getPosition().setY(231.6f);
        avatar.setMotionState(MotionState.MOTION_STATE_RUN);
        var fixed = tick();
        assertSame(before, fixed);
        assertSame(stand, shelf());
        assertTrue(marker.shelfPosition().equal3d(stand.getPosition()));
        assertTrue(marker.center().equal3d(fixed.getPosition()));
        host.getPosition().addY(3);
        assertSame(fixed, tick());
        assertEquals(239.0284f, marker.center().getY());
    }

    @Test
    void realOrUnavailableShelvesNeverDuplicateOrDisableTheMachine() {
        var real = new EntityGadget(scene, 70294009, host.activities.getOpenGiftBoxes().get(0).shelfPosition());
        scene.addEntity(real);
        assertNotNull(tick());
        assertNull(shelf());
        assertTrue(scene.isInScene(real));
        scene.removeEntity(real);
        assertNotNull(tick());
        assertNotNull(shelf());
        GameData.getGadgetDataMap().remove(70294009);
        assertNotNull(tick());
        assertNull(shelf());
        GameData.getGadgetDataMap().put(70294009, machines.get(70294009));
        assertNotNull(tick());
        assertNotNull(shelf());
    }

    @Test
    void arrivalAtTheCorrectHeightLocksTheBoxInPlace() {
        host.getPosition().addX(20);
        var box = tick();
        host.getPosition().addX(-18);
        assertSame(box, tick());
        host.getPosition().addY(4);
        assertSame(box, tick());
    }

    @Test
    void scriptsStaticSpawnsAndMissingResourcesTakePrecedence() throws Exception {
        assertNotNull(tick());
        groups.put(610003030, allocate(SceneGroupInstance.class));
        assertNull(tick());
        groups.clear();
        var real = new EntityGadget(scene, 70291201, host.getPosition());
        scene.addEntity(real);
        assertNull(tick());
        assertTrue(scene.isInScene(real));
        scene.removeEntity(real);
        GameData.getGadgetDataMap().remove(70291201);
        assertNull(tick());
        GameData.getGadgetDataMap().put(70291201, machines.get(70291201));
        assertNotNull(tick());
    }

    @Test
    void loadStateQuestingMultiplayerAndScheduleGuardTheScene() throws Exception {
        host.setSceneLoadState(Player.SceneLoadState.LOADING);
        assertNull(tick());
        host.setSceneLoadState(Player.SceneLoadState.LOADED);
        assertNotNull(tick());
        GAME_OPTIONS.questing.enabled = true;
        assertNull(tick());
        GAME_OPTIONS.questing.enabled = false;
        set(host.getWorld(), World.class, "isMultiplayer", true);
        assertNull(tick());
        set(host.getWorld(), World.class, "isMultiplayer", false);
        var box = tick();
        schedule.setScheduleId(2032002);
        interact(box.getId(), box.getGadgetId(), 1, false);
        assertNotSame(box, tick());
        schedule.setCloseTime(new Date(1));
        assertNull(tick());
        schedule.setCloseTime(schedule.getEndTime());
        schedule.setEndTime(new Date(1));
        assertNull(tick());
    }

    @Test
    void badRequestsAndMissingAvatarCannotInteractOrConsumeTheBox() throws Exception {
        var box = tick();
        int id = box.getId();
        int gadget = box.getGadgetId();
        interact(id, gadget, 2, false);
        interact(id, 70291207, 1, false);
        host.getPosition().addX(10);
        interact(id, gadget, 1, false);
        host.getPosition().addX(-10);
        scene.getEntities().remove(avatar.getId());
        interact(id, gadget, 1, false);
        scene.getEntities().put(avatar.getId(), avatar);
        interact(id, gadget, 1, true);
        assertSame(box, tick());
    }
}
