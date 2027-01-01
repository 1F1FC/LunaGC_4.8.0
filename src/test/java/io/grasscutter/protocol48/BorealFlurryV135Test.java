package io.grasscutter.protocol48;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;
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
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.player.TeamManager;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AbilityInvokeEntryHeadOuterClass.AbilityInvokeEntryHead;
import emu.grasscutter.net.proto.AbilityInvokeEntryOuterClass.AbilityInvokeEntry;
import emu.grasscutter.net.proto.MotionStateOuterClass.MotionState;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.net.proto48.AbilityMessages48;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.scripts.SceneScriptManager;
import emu.grasscutter.scripts.data.ScriptArgs;
import emu.grasscutter.server.game.GameServer;
import emu.grasscutter.server.game.GameServerPacketHandler;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.utils.Utils;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Future;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import sun.misc.Unsafe;

class BorealFlurryV135Test {
    static final int GATE = 70331522;
    static final Gson JSON = new Gson();
    static final int SHOOT = Utils.abilityHash("ActivityAbility_OceanCurrent_Shoot_V4_8_Air");
    private static final int CONTROL = 70360001;
    static GadgetData gateData, controlData;
    static final Map<Integer, GadgetData> templates = new HashMap<>();
    final Map<Integer, GadgetData> replaced = new HashMap<>();
    static GameServerPacketHandler router;
    static Unsafe memory;

    @BeforeAll
    static void init() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        var field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        memory = (Unsafe) field.get(null);
        for (var row :
                JsonParser.parseString(
                                Files.readString(Path.of("resources/ExcelBinOutput/GadgetExcelConfigData.json")))
                        .getAsJsonArray()) {
            int id = row.getAsJsonObject().get("id").getAsInt();
            if (id == CONTROL) controlData = JSON.fromJson(row, GadgetData.class);
            if (id == GATE) gateData = JSON.fromJson(row, GadgetData.class);
            if (Set.of(70291191, 70291192, 70291205, 70291204).contains(id))
                templates.put(id, JSON.fromJson(row, GadgetData.class));
        }
        assertEquals("SceneObj_Air_OceanCurrent_Entrance", gateData.getJsonName());
        router = new GameServerPacketHandler(PacketHandler.class);
    }

    static void set(Object obj, Class<?> owner, String name, Object value) throws Exception {
        var f = owner.getDeclaredField(name);
        f.setAccessible(true);
        f.set(obj, value);
    }

    static class Host extends Player {
        ActivityManager activities;
        TeamManager teams = new TeamManager(this);
        List<BasePacket> sent = new ArrayList<>();

        @Override
        public ActivityManager getActivityManager() {
            return activities;
        }

        @Override
        public TeamManager getTeamManager() {
            return teams;
        }

        @Override
        public void sendPacket(BasePacket packet) {
            try {
                sent.add(Objects.requireNonNull(Protocol48.outbound(packet)));
            } catch (Exception ex) {
                throw new AssertionError(ex);
            }
        }

        @Override
        public void save() {
            fail("Unexpected player save");
        }
    }

    static class Session extends GameSession {
        Host host;

        Session(Host host) {
            super(null);
            this.host = host;
        }

        @Override
        public Player getPlayer() {
            return host;
        }

        @Override
        public SessionState getState() {
            return SessionState.ACTIVE;
        }

        @Override
        public void send(BasePacket packet) {
            host.sendPacket(packet);
        }
    }

    // No database, Lua worker, sockets or live world registration.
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
        Room() {
            super(null, null);
        }

        @Override
        public void broadcastPacket(BasePacket packet) {
            getHost().sendPacket(packet);
        }

        @Override
        public void saveGroups() {}
    }

    boolean questing;
    GadgetData previous;
    ActivityConfigItem schedule, old;
    Map<Integer, ActivityConfigItem> configs;
    Host host;
    Session session;
    Room scene;
    EntityAvatar avatar;
    FairyTalesCurrent48 current;
    PlayerActivityData progress;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void prepare() throws Exception {
        // The real gadget table also contains the v144 worktop. All tests must exercise this case.
        assertNotNull(controlData);
        replaced.put(CONTROL, GameData.getGadgetDataMap().put(CONTROL, controlData));
        questing = GAME_OPTIONS.questing.enabled;
        GAME_OPTIONS.questing.enabled = false;
        previous = GameData.getGadgetDataMap().put(GATE, gateData);
        var field = ActivityManager.class.getDeclaredField("activityConfigItemMap");
        field.setAccessible(true);
        configs = (Map<Integer, ActivityConfigItem>) field.get(null);
        schedule = new ActivityConfigItem();
        schedule.setActivityId(2032);
        schedule.setActivityType(4802);
        schedule.setScheduleId(2032001);
        schedule.setBeginTime(new Date(System.currentTimeMillis() - 7 * 86400000L));
        schedule.setEndTime(new Date(System.currentTimeMillis() + 86400000L));
        schedule.setOpenTime(schedule.getBeginTime());
        schedule.setCloseTime(schedule.getEndTime());
        old = configs.put(2032, schedule);

        host = new Host();
        host.setUid(3333);
        session = new Session(host);
        host.activities = (ActivityManager) memory.allocateInstance(ActivityManager.class);
        progress = new SavedActivityV64();
        progress.setActivityId(2032);
        progress.setUid(3333);
        progress.setWatcherInfoMap(new HashMap<>());
        var handler = new DefaultActivityHandler();
        handler.setActivityConfigItem(schedule);
        schedule.setActivityHandler(handler);
        set(
                host.activities,
                ActivityManager.class,
                "conditionExecutor",
                new emu.grasscutter.game.activity.condition.ActivityConditionExecutor() {
                    @Override
                    public List<Integer> getMeetActivitiesConditions(List<Integer> ids) {
                        return List.of();
                    }

                    @Override
                    public boolean meetsCondition(int id) {
                        return false;
                    }
                });
        set(host.activities, ActivityManager.class, "playerActivityDataMap", Map.of(2032, progress));
        var world = (World) memory.allocateInstance(World.class);
        set(world, World.class, "host", host);
        set(world, World.class, "entity", memory.allocateInstance(EntityWorld.class));
        host.setWorld(world);
        scene = (Room) memory.allocateInstance(Room.class);
        set(scene, Scene.class, "world", world);
        set(scene, Scene.class, "players", new ArrayList<>(List.of(host)));
        set(scene, Scene.class, "entities", new HashMap<Integer, GameEntity>());
        set(scene, Scene.class, "weaponEntities", new HashMap<Integer, GameEntity>());
        set(scene, Scene.class, "sceneData", JSON.fromJson("{\"id\":100}", SceneData.class));
        scene.setDontDestroyWhenEmpty(true);
        var scripts = (Scripts) memory.allocateInstance(Scripts.class);
        set(scripts, SceneScriptManager.class, "sceneGroupsInstances", new HashMap<>());
        set(scene, Scene.class, "scriptManager", scripts);
        var ctor = FairyTalesCurrent48.class.getDeclaredConstructor(Scene.class);
        ctor.setAccessible(true);
        current = ctor.newInstance(scene);
        set(scene, Scene.class, "fairyTalesCurrent", current);
        host.setScene(scene);
        host.setSceneId(100);
        host.setSceneLoadState(Player.SceneLoadState.LOADED);
        host.teams.setEntity((EntityTeam) memory.allocateInstance(EntityTeam.class));
        set(host.teams.getEntity(), GameEntity.class, "id", 150994951);
        var character = new Avatar();
        set(character, Avatar.class, "owner", host);
        set(character, Avatar.class, "avatarData", new AvatarData());
        avatar = new EntityAvatar(scene, character);
        avatar.setMotionState(MotionState.MOTION_STATE_STANDBY);
        host.teams.getActiveTeam().add(avatar);
        scene.getEntities().put(avatar.getId(), avatar);
        host.getPosition().set(213.4f, 423, -601.7f);
    }

    @AfterEach
    void restore() {
        replaced.forEach(
                (id, data) -> {
                    if (data == null) GameData.getGadgetDataMap().remove(id.intValue());
                    else GameData.getGadgetDataMap().put(id.intValue(), data);
                });
        GAME_OPTIONS.questing.enabled = questing;
        if (old == null) configs.remove(2032);
        else configs.put(2032, old);
        if (previous == null) GameData.getGadgetDataMap().remove(GATE);
        else GameData.getGadgetDataMap().put(GATE, previous);
    }

    private EntityGadget gate() {
        return (EntityGadget)
                scene.getEntities().values().stream()
                        .filter(e -> e instanceof FairyTalesCurrent48.Entrance)
                        .findFirst()
                        .orElse(null);
    }

    private UnknownFieldSet message(int opcode) throws Exception {
        var matches = host.sent.stream().filter(p -> p.getOpcode() == opcode).toList();
        assertEquals(1, matches.size(), "Expected exactly one cmd " + opcode);
        return UnknownFieldSet.parseFrom(matches.get(0).getData());
    }

    private static long number(UnknownFieldSet message, int tag) {
        return message.getField(tag).getVarintList().stream().findFirst().orElse(0L);
    }

    private static UnknownFieldSet child(UnknownFieldSet message, int tag) throws Exception {
        return UnknownFieldSet.parseFrom(message.getField(tag).getLengthDelimitedList().get(0));
    }

    private void interact(int id, int gadget) {
        var payload =
                UnknownFieldSet.newBuilder()
                        .mergeVarintField(7, gadget)
                        .mergeVarintField(8, id)
                        .mergeVarintField(9, 1)
                        .build()
                        .toByteArray();
        router.handle(session, 1214, new byte[0], payload);
    }

    @ParameterizedTest
    @CsvSource({
        "213.4,423,-601.7,610002018,18057,78101,910002004,6",
        "251.8,391,311.5,610002005,5002,78102,910002002,6",
        "953.6,254,636.3,610002004,4002,78103,910002003,8.1"
    })
    void threeEntrancesAndNativeRequests(
            float x, float y, float z, int group, int config, int gallery, int route, float speed)
            throws Exception {
        host.getPosition().set(x, y, z);
        current.tick();
        current.tick();
        var gate = assertGate();
        var entity = child(message(21014), 8);
        assertEquals(gate.getId(), number(entity, 2));
        var gadget = child(entity, 13);
        assertEquals(GATE, number(gadget, 1));
        assertEquals(group, number(gadget, 2));
        assertEquals(config, number(gadget, 3));
        assertEquals(1, number(gadget, 10));
        assertEquals(0, gate.getPosition().computeDistance(host.getPosition()), 0.01);
        var baseline = avatar.getAbilityControlBlock();
        host.sent.clear();
        interact(gate.getId(), GATE);
        assertEquals(gate.getId(), number(message(20442), 3));
        assertEquals(0, number(message(20442), 10));
        assertEquals(gallery, number(message(29611), 14));
        assertEquals(host.getUid(), number(message(29611), 15));
        var move = message(1808);
        assertEquals(route, number(move, 10));
        assertEquals(0, number(move, 12));
        assertEquals(1, number(move, 13));
        assertEquals(speed, Float.intBitsToFloat(move.getField(6).getFixed32List().get(0)));
        assertEquals(avatar.getId(), number(message(81), 1));
        assertTrue(
                avatar.getAbilityControlBlock().getAbilityEmbryoListList().stream()
                        .anyMatch(e -> e.getAbilityNameHash() == SHOOT));
        assertNull(gate());
        host.sent.clear();
        interact(gate.getId(), GATE);
        current.tick();
        assertNull(gate());
        assertEquals(0, number(message(20442), 10));
        assertEquals(1, host.sent.size(), "Duplicate must acknowledge without restarting");
        host.sent.clear();
        scene.removePlayer(host);
        assertEquals(5, number(message(988), 12));
        assertEquals(gallery, number(message(988), 15));
        assertEquals(baseline, avatar.getAbilityControlBlock());
        assertTrue(progress.getWatcherInfoMap().isEmpty());
        assertTrue(progress.getFairyTalesCoins(2032001).isEmpty());
    }

    private EntityGadget assertGate() {
        var gate = gate();
        assertNotNull(gate);
        return gate;
    }

    private static final int GATE_HASH = Utils.abilityHash("SceneObj_Air_OceanCurrent_Entrance");

    private UnknownFieldSet gateChange(int gate, int slot, int instance, UnknownFieldSet change) {
        var head = UnknownFieldSet.newBuilder()
                .mergeVarintField(9, gate)
                .mergeVarintField(14, slot)
                .mergeVarintField(3, instance)
                .build();
        return UnknownFieldSet.newBuilder()
                .mergeVarintField(1, avatar.getId())
                .mergeVarintField(4, 7)
                .mergeVarintField(14, 1)
                .mergeLengthDelimitedField(15, head.toByteString())
                .mergeLengthDelimitedField(3, change.toByteString())
                .build();
    }

    private static UnknownFieldSet abilityPacket(UnknownFieldSet... events) {
        var packet = UnknownFieldSet.newBuilder();
        for (var event : events) packet.mergeLengthDelimitedField(1, event.toByteString());
        return packet.build();
    }

    private void changes(UnknownFieldSet... events) {
        router.handle(session, 1379, new byte[0], abilityPacket(events).toByteArray());
    }

    @ParameterizedTest
    @CsvSource({
        "213.4,447.02936,-601.7,78101,910002004",
        "251.8,391,311.5,78102,910002002",
        "953.6,245.71677,636.3,78103,910002003"
    })
    void originalButtonOnlyEvenWithWorktopResources(
            float x, float y, float z, int gallery, int route) throws Exception {
        host.getPosition().set(x, y, z);
        current.tick();
        current.tick();
        var gate = assertGate();
        assertEquals(2, scene.getEntities().size());
        var appear = message(21014);
        assertEquals(1, appear.getField(8).getLengthDelimitedList().size());
        var model = child(child(appear, 8), 13);
        assertEquals(GATE, number(model, 1));
        assertEquals(1, number(model, 10));
        assertFalse(model.hasField(14), "The original widget must not carry worktop options");
        host.sent.clear();
        gateInvoke(avatar.getId(), gate.getId(), 1, 0, modifier(GATE_HASH, 2, 0));
        assertEquals(gallery, number(message(29611), 14));
        assertEquals(route, number(message(1808), 10));
        assertEquals(1, scene.getEntities().size());
    }

    @ParameterizedTest
    @CsvSource({"0,78101,910002004", "1,78102,910002002", "2,78103,910002003"})
    void originalButtonCanStartFromItsTwoClickActionsWithoutSign(
            int index, int gallery, int route) throws Exception {
        host.getPosition().set(host.activities.getOpenCurrentLevels().get(index).center());
        current.tick();
        int gate = assertGate().getId();
        host.sent.clear();
        var reset = gateChange(gate, 1, 31, modifier(GATE_HASH, 1, 0));
        var check = gateChange(gate, 1, 32, modifier(GATE_HASH, 0, 0));
        if (index == 1) {
            changes(reset);
            assertTrue(host.sent.isEmpty());
            changes(check);
        } else {
            changes(reset, check);
        }
        assertNull(gate());
        changes(reset, check, gateChange(gate, 1, 33, modifier(GATE_HASH, 2, 0)));
        assertEquals(gallery, number(message(29611), 14));
        assertEquals(route, number(message(1808), 10));
        assertEquals(avatar.getId(), number(message(81), 1));
        assertTrue(progress.getWatcherInfoMap().isEmpty());
    }

    @ParameterizedTest(name = "UnionCmdNotify original button, gallery {1}, route {2}")
    @CsvSource({"0,78101,910002004", "1,78102,910002002", "2,78103,910002003"})
    void originalButtonInUnionWithInterleavedStateReset(int index, int gallery, int route)
            throws Exception {
        var server = (GameServer) memory.allocateInstance(GameServer.class);
        set(server, GameServer.class, "packetHandler", router);
        set(session, GameSession.class, "server", server);
        host.getPosition().set(host.activities.getOpenCurrentLevels().get(index).center());
        current.tick();
        int gate = assertGate().getId();
        host.sent.clear();

        // Observed on the first course: ResetGV, an untargeted GV_StateValid=0, then
        // PreShootStateCheck. The gate is referenced in both the head and the change.
        var parent = modifier(GATE_HASH, 0, 0).toBuilder()
                .clearField(4).clearField(8).mergeVarintField(9, gate).build();
        var reset = gateChange(gate, 1, 24, parent.toBuilder().mergeVarintField(4, 1).build());
        var zero = UnknownFieldSet.newBuilder()
                .mergeVarintField(1, avatar.getId())
                .mergeVarintField(4, 7)
                .mergeVarintField(14, 7)
                .mergeLengthDelimitedField(3, scalarValue("GV_StateValid", 0).toBuilder()
                        .clearField(3).build().toByteString())
                .build();
        var check = gateChange(gate, 1, 25, parent);
        unionAbilities(zero);
        assertEquals(gate, assertGate().getId());
        assertTrue(host.sent.isEmpty());
        if (index == 1) {
            unionAbilities(reset, zero);
            assertEquals(gate, assertGate().getId());
            assertTrue(host.sent.isEmpty());
            unionAbilities(check);
        } else {
            unionAbilities(reset, zero, check);
        }
        assertNull(gate());
        unionAbilities(reset, zero, check);
        assertEquals(gallery, number(message(29611), 14));
        assertEquals(route, number(message(1808), 10));
        assertTrue(progress.getWatcherInfoMap().isEmpty());
    }

    private void unionAbilities(UnknownFieldSet... events) {
        var command = UnknownFieldSet.newBuilder()
                .mergeVarintField(12, 1379)
                .mergeLengthDelimitedField(7, abilityPacket(events).toByteString())
                .build();
        var union = UnknownFieldSet.newBuilder()
                .mergeLengthDelimitedField(7, command.toByteString()).build();
        router.handle(session, 21127, new byte[0], union.toByteArray());
    }

    @Test
    void originalButtonAlsoWorksInClientAbilityChangeWithDefaultFieldsOmitted() throws Exception {
        current.tick();
        int gate = assertGate().getId();
        host.sent.clear();
        var reset = gateChange(gate, 1, 31, modifier(GATE_HASH, 1, 0));
        // Added and PreShootStateCheck both have wire value zero.
        var check = gateChange(gate, 1, 32, modifier(GATE_HASH, 0, 0).toBuilder()
                .clearField(4).clearField(8).build());
        var change = UnknownFieldSet.newBuilder()
                .mergeVarintField(15, avatar.getId())
                .mergeLengthDelimitedField(5, reset.toByteString())
                .mergeLengthDelimitedField(5, check.toByteString())
                .build();
        router.handle(session, 23417, new byte[0], change.toByteArray());
        assertEquals(78101, number(message(29611), 14));
        assertEquals(910002004, number(message(1808), 10));
    }

    @Test
    void staleRemovedOrReusedResetCannotStartTheNextCheck() throws Exception {
        current.tick();
        var entrance = assertGate();
        int gate = entrance.getId();
        host.sent.clear();
        var reset = gateChange(gate, 1, 31, modifier(GATE_HASH, 1, 0));
        var check = gateChange(gate, 1, 32, modifier(GATE_HASH, 0, 0));
        changes(reset, gateChange(gate, 1, 31, modifier(GATE_HASH, 0, 0)));
        changes(reset, gateChange(gate, 1, 31, modifier(GATE_HASH, 1, 1)), check);
        avatar.setMotionState(MotionState.MOTION_STATE_FLY);
        changes(reset, check);
        avatar.setMotionState(MotionState.MOTION_STATE_STANDBY);
        changes(reset);
        set(entrance, FairyTalesCurrent48.Entrance.class, "resetAt", System.nanoTime() - 1_000_000_000L);
        changes(check);
        assertTrue(host.sent.isEmpty());
        assertSame(entrance, gate());
        changes(reset, check);
        assertEquals(78101, number(message(29611), 14));
    }

    @Test
    void validationValueMustComeFromTheActiveAvatarAndTargetTheLiveGate() throws Exception {
        current.tick();
        int id = assertGate().getId();
        host.sent.clear();
        var valid = scalarValue("GV_StateValid", 1);
        gateInvoke(avatar.getId(), 0, 7, 0, valid);
        gateInvoke(avatar.getId(), id + 1, 7, 0, valid);
        gateInvoke(avatar.getId() + 1, id, 7, 0, valid);
        gateInvoke(avatar.getId(), id, 7, 0, scalarValue("GV_StateValid", 0));
        gateInvoke(avatar.getId(), id, 7, 0, scalarValue("GV_Dead", 1));
        assertTrue(host.sent.isEmpty());
        assertEquals(id, assertGate().getId());
        gateInvoke(avatar.getId(), id, 7, 0, valid);
        gateInvoke(avatar.getId(), id, 7, 0, valid);
        assertEquals(78101, number(message(29611), 14));
        assertEquals(910002004, number(message(1808), 10));
        assertTrue(progress.getWatcherInfoMap().isEmpty());
    }

    @Test
    void originalButtonSupportsAnImplicitParentOnlyOnTheLiveGateAbility() throws Exception {
        current.tick();
        int gate = assertGate().getId();
        host.sent.clear();
        var sign = UnknownFieldSet.newBuilder().mergeVarintField(4, 2).build();
        changes(gateChange(gate + 1, 1, 23, sign), gateChange(gate, 2, 24, sign),
                gateChange(gate, 1, 25, modifier(SHOOT, 2, 0)), gateChange(0, 1, 26, sign));
        assertTrue(host.sent.isEmpty());
        changes(gateChange(gate, 1, 27, sign));
        assertEquals(78101, number(message(29611), 14));
    }

    @Test
    void originalButtonCanReferenceTheGateInTheApplyField() throws Exception {
        current.tick();
        int gate = assertGate().getId();
        host.sent.clear();
        var sign = modifier(GATE_HASH, 2, 0).toBuilder().mergeVarintField(9, gate).build();
        changes(gateChange(gate + 1, 1, 32, sign));
        assertTrue(host.sent.isEmpty());
        changes(gateChange(0, 1, 33, sign));
        assertEquals(78101, number(message(29611), 14));
    }

    @Test
    void clickActionsCannotCrossGatesOrUseRemovalsAndEffects() throws Exception {
        current.tick();
        int gate = assertGate().getId();
        host.sent.clear();
        var reset = gateChange(gate, 1, 31, modifier(GATE_HASH, 1, 0));
        var check = gateChange(gate, 1, 32, modifier(GATE_HASH, 0, 0));
        changes(check, reset, gateChange(gate, 1, 32, modifier(GATE_HASH, 0, 1)),
                gateChange(gate, 1, 34, modifier(GATE_HASH, 3, 0)),
                gateChange(gate, 1, 35, modifier(GATE_HASH, 4, 0)));
        assertTrue(host.sent.isEmpty());
        host.getPosition().addY(22);
        current.tick();
        int fresh = assertGate().getId();
        assertNotEquals(gate, fresh);
        host.sent.clear();
        changes(check, gateChange(fresh, 1, 36, modifier(GATE_HASH, 0, 0)));
        assertTrue(host.sent.isEmpty());
        host.getPosition().addY(7);
        changes(gateChange(fresh, 1, 37, modifier(GATE_HASH, 1, 0)),
                gateChange(fresh, 1, 38, modifier(GATE_HASH, 0, 0)));
        host.getPosition().addY(-7);
        changes(gateChange(fresh, 1, 39, modifier(GATE_HASH, 0, 0)));
        assertTrue(host.sent.isEmpty());
        assertEquals(fresh, assertGate().getId());
    }

    @Test
    void noWorktopAfterLandingRetryOrExit() throws Exception {
        avatar.setMotionState(MotionState.MOTION_STATE_FLY);
        current.tick();
        var first = assertGate();
        host.getPosition().setY(446.4f);
        avatar.setMotionState(MotionState.MOTION_STATE_RUN);
        current.tick();
        assertNotSame(first, assertGate());
        assertEquals(2, scene.getEntities().size());
        assertTrue(assertGate().isInteractEnabled());
        interact(assertGate().getId(), GATE);
        for (int i = 0; i < 12; i++) current.tick();
        assertEquals(6, number(message(988), 12));
        assertEquals(2, scene.getEntities().size());
        assertTrue(assertGate().isInteractEnabled());
        scene.removePlayer(host);
        assertTrue(scene.getEntities().isEmpty());
    }

    @Test
    void groundCalibrationKeepAndUnload() {
        host.getPosition().set(214, 448, -602);
        avatar.setMotionState(MotionState.MOTION_STATE_FLY);
        current.tick();
        var first = assertGate();
        assertEquals(423f, first.getPosition().getY());
        avatar.setMotionState(MotionState.MOTION_STATE_RUN);
        host.getPosition().setY(419f);
        current.tick();
        var second = assertGate();
        assertNotSame(first, second);
        assertEquals(419f, second.getPosition().getY());
        host.getPosition().addX(60);
        current.tick();
        assertSame(second, gate());
        host.getPosition().addX(15);
        current.tick();
        assertNull(gate());
        host.getPosition().addX(-75);
        current.tick();
        assertNotSame(second, assertGate());
    }

    @Test
    void respectsUnlockDatesAndSceneOwnership() throws Exception {
        host.getPosition().set(953.6f, 254, 636.3f);
        schedule.setBeginTime(new Date(System.currentTimeMillis() - 4 * 86400000L));
        current.tick();
        assertNull(gate());
        schedule.setBeginTime(new Date(System.currentTimeMillis() - 5 * 86400000L - 3600000L));
        schedule.setOpenTime(new Date(System.currentTimeMillis() - 10000));
        current.tick();
        assertGate();
        GAME_OPTIONS.questing.enabled = true;
        current.tick();
        assertNull(gate());
        GAME_OPTIONS.questing.enabled = false;
        host.setSceneLoadState(Player.SceneLoadState.LOADING);
        current.tick();
        assertNull(gate());
        host.setSceneLoadState(Player.SceneLoadState.LOADED);
        set(host.getWorld(), World.class, "isMultiplayer", true);
        current.tick();
        assertNull(gate());
        set(host.getWorld(), World.class, "isMultiplayer", false);
        var other = new EntityGadget(scene, GATE, host.getPosition());
        other.setGroupId(610002004);
        other.setConfigId(4002);
        scene.addEntity(other);
        current.tick();
        assertNull(gate());
        assertSame(other, scene.getEntityById(other.getId()));
        scene.removeEntity(other, VisionType.VISION_TYPE_REMOVE);
        current.tick();
        assertGate();
        schedule.setCloseTime(new Date(0));
        current.tick();
        assertNull(gate());
    }

    @Test
    void rejectsStaleWrongAndRemoteRequests() throws Exception {
        current.tick();
        var id = assertGate().getId();
        interact(id, GATE + 1);
        assertNotEquals(0, number(message(20442), 10));
        host.sent.clear();
        host.getPosition().addY(12);
        interact(id, GATE);
        assertNotEquals(0, number(message(20442), 10));
        host.sent.clear();
        host.getPosition().addY(-12);
        schedule.setCloseTime(new Date(0));
        interact(id, GATE);
        assertNotEquals(0, number(message(20442), 10));
        assertEquals(1, host.sent.size());
    }

    // Use the native 4.8 field numbers. The normal gadget request (1214) is not required.
    private void gateInvoke(int source, int target, int arg, int local, UnknownFieldSet data) {
        var head =
                UnknownFieldSet.newBuilder()
                        .mergeVarintField(9, target)
                        .mergeVarintField(11, local)
                        .mergeVarintField(14, 1);
        if (arg == 1) head.mergeVarintField(3, 33);
        var entry =
                UnknownFieldSet.newBuilder()
                        .mergeVarintField(1, source)
                        .mergeVarintField(4, 7)
                        .mergeVarintField(14, arg)
                        .mergeLengthDelimitedField(15, head.build().toByteString());
        if (data != null) entry.mergeLengthDelimitedField(3, data.toByteString());
        router.handle(
                session,
                1379,
                new byte[0],
                UnknownFieldSet.newBuilder()
                        .mergeLengthDelimitedField(1, entry.build().toByteString())
                        .build()
                        .toByteArray());
    }

    @ParameterizedTest
    @CsvSource({
        "213.4,446.22723,-601.7,78101,910002004",
        "251.8,391,311.5,78102,910002002",
        "953.6,254,636.3,78103,910002003"
    })
    void startButtonWithoutGadgetInteract(float x, float y, float z, int gallery, int route)
            throws Exception {
        host.getPosition().set(x, y, z);
        current.tick();
        int gate = assertGate().getId();
        host.sent.clear();
        gateInvoke(gate, 0, 112, 18, null);
        assertNull(gate());
        // Retransmit, then deliver the delayed nested action for the same click.
        gateInvoke(gate, 0, 112, 18, null);
        gateInvoke(avatar.getId(), gate, 0, (6 << 15) | 18, null);
        assertEquals(gallery, number(message(29611), 14));
        assertEquals(route, number(message(1808), 10));
        assertEquals(avatar.getId(), number(message(81), 1));
        assertTrue(host.sent.stream().noneMatch(p -> p.getOpcode() == 20442));
        assertTrue(progress.getWatcherInfoMap().isEmpty());
    }

    @Test
    void sameGateCanOwnAndReceiveEnterAction() throws Exception {
        current.tick();
        int gate = assertGate().getId();
        gateInvoke(gate, gate, 0, (6 << 15) | 18, null);
        assertEquals(78101, number(message(29611), 14));
        assertEquals(910002004, number(message(1808), 10));
    }

    private UnknownFieldSet modifier(int parent, int index, int action) {
        var ability = UnknownFieldSet.newBuilder().mergeVarintField(2, parent).build();
        return UnknownFieldSet.newBuilder()
                .mergeLengthDelimitedField(1, ability.toByteString())
                .mergeVarintField(4, index)
                .mergeVarintField(8, action)
                .build();
    }

    @Test
    void unrelatedOrReversedModifiersNeverCountAsAClick() throws Exception {
        current.tick();
        int gate = assertGate().getId(), actor = avatar.getId();
        int parent = Utils.abilityHash("SceneObj_Air_OceanCurrent_Entrance");
        host.sent.clear();
        gateInvoke(actor, gate, 1, 0, modifier(parent, 0, 0));
        gateInvoke(actor, gate, 1, 0, modifier(parent, 1, 0));
        gateInvoke(actor, gate, 1, 0, modifier(parent, 2, 1));
        gateInvoke(actor, gate, 1, 0, modifier(SHOOT, 2, 0));
        gateInvoke(actor, 7, 1, 0, modifier(parent, 2, 0));
        gateInvoke(gate, 0, 1, 0, modifier(parent, 3, 0));
        gateInvoke(gate, 0, 1, 0, modifier(parent, 4, 0));
        assertEquals(gate, assertGate().getId());
        assertTrue(host.sent.isEmpty());
        gateInvoke(actor, gate, 1, 0, modifier(parent, 2, 0));
        assertEquals(78101, number(message(29611), 14));
        assertEquals(910002004, number(message(1808), 10));
    }

    @Test
    void unrelatedMixinsStaleGatesAndRemoteClicksDoNotStart() throws Exception {
        current.tick();
        var first = assertGate();
        int gate = first.getId(), actor = avatar.getId();
        host.sent.clear();
        gateInvoke(gate, actor, 112, 10, null);
        gateInvoke(gate, actor, 119, 18, null);
        gateInvoke(gate, actor, 0, 18, null);
        gateInvoke(actor, actor, 112, 18, null);
        gateInvoke(gate, 77, 112, 18, null);
        gateInvoke(gate + 1, actor, 112, 18, null);
        host.getPosition().addY(8);
        gateInvoke(gate, actor, 112, 18, null);
        assertSame(first, gate());
        assertTrue(host.sent.isEmpty());
        current.tick();
        var next = assertGate();
        assertNotSame(first, next);
        gateInvoke(gate, actor, 112, 18, null);
        assertSame(next, gate());
        gateInvoke(actor, next.getId(), 112, 18, null);
        assertEquals(78101, number(message(29611), 14));
    }

    @Test
    void gateActionAndEndOfRoute() throws Exception {
        current.tick();
        var gate = assertGate();
        var head = AbilityInvokeEntryHead.newBuilder().setTargetId(avatar.getId());
        var entry = AbilityInvokeEntry.newBuilder().setEntityId(gate.getId());
        assertFalse(current.onAbility(host, entry.setHead(head.setLocalId((5 << 15) | 18)).build()));
        assertFalse(
                current.onAbility(
                        host, entry.setHead(head.setLocalId((6 << 15) | 18).setTargetId(17)).build()));
        AbilityMessages48.process(host, entry.setHead(head.setTargetId(avatar.getId())).build());
        assertEquals(78101, number(message(29611), 14));
        host.getPosition().set(55.1f, 455.76f, -519.61f);
        current.tick();
        assertEquals(9, number(message(988), 12));
        assertNull(gate());
        assertTrue(progress.getWatcherInfoMap().isEmpty());
    }

    @Test
    void retriableIfCurveNeverStartedAndPauseDoesNotConsumeTime() throws Exception {
        current.tick();
        var gate = assertGate();
        interact(gate.getId(), GATE);
        scene.setPaused(true);
        for (int i = 0; i < 20; i++) current.tick();
        assertNull(gate());
        scene.setPaused(false);
        for (int i = 0; i < 11; i++) current.tick();
        assertNull(gate());
        current.tick();
        assertEquals(6, number(message(988), 12));
        var next = assertGate();
        assertNotSame(gate, next);
        host.sent.clear();
        interact(gate.getId(), GATE);
        assertNotEquals(0, number(message(20442), 10));
        assertSame(next, gate());
        interact(next.getId(), GATE);
        assertEquals(78101, number(message(29611), 14));
    }

    @Test
    void nativeAbilityPathAndLeavingTheCurrent() throws Exception {
        current.tick();
        var gate = assertGate();
        var head =
                UnknownFieldSet.newBuilder()
                        .mergeVarintField(9, avatar.getId())
                        .mergeVarintField(11, (6 << 15) | 18)
                        .build();
        var entry =
                UnknownFieldSet.newBuilder()
                        .mergeVarintField(1, gate.getId())
                        .mergeLengthDelimitedField(15, head.toByteString())
                        .build();
        var packet =
                UnknownFieldSet.newBuilder().mergeLengthDelimitedField(1, entry.toByteString()).build();
        router.handle(session, 1379, new byte[0], packet.toByteArray());
        assertEquals(910002004, number(message(1808), 10));
        avatar.setMotionState(MotionState.MOTION_STATE_OCEAN_CURRENT);
        for (int i = 0; i < 18; i++) current.tick();
        assertNull(gate());
        avatar.setMotionState(MotionState.MOTION_STATE_STANDBY);
        current.tick();
        current.tick();
        assertNull(gate());
        avatar.setMotionState(MotionState.MOTION_STATE_OCEAN_CURRENT);
        current.tick();
        avatar.setMotionState(MotionState.MOTION_STATE_STANDBY);
        current.tick();
        current.tick();
        current.tick();
        assertEquals(2, number(message(988), 12));
        assertGate();
    }

    @Test
    void closingActivityDisablesRunAndRemovesAbility() throws Exception {
        current.tick();
        var base = avatar.getAbilityControlBlock();
        interact(assertGate().getId(), GATE);
        schedule.setCloseTime(new Date(0));
        current.tick();
        assertEquals(12, number(message(988), 12));
        assertNull(gate());
        assertEquals(base, avatar.getAbilityControlBlock());
    }

    @Test
    void avatarChangeAndTimeoutReleaseTheGate() throws Exception {
        current.tick();
        var base = avatar.getAbilityControlBlock();
        interact(assertGate().getId(), GATE);
        host.teams.getActiveTeam().clear();
        current.tick();
        assertEquals(4, number(message(988), 12));
        assertEquals(base, avatar.getAbilityControlBlock());
        host.teams.getActiveTeam().add(avatar);
        host.sent.clear();
        interact(assertGate().getId(), GATE);
        avatar.setMotionState(MotionState.MOTION_STATE_OCEAN_CURRENT);
        for (int i = 0; i < 240; i++) current.tick();
        assertEquals(1, number(message(988), 12));
        assertEquals(base, avatar.getAbilityControlBlock());
    }

    private String scoreKey;
    private int activeGallery;

    private void beginFlight(int gallery) throws Exception {
        assertEquals(4, templates.size());
        templates.forEach(
                (id, data) -> replaced.put(id, GameData.getGadgetDataMap().put(id.intValue(), data)));
        var level = host.activities.getOpenCurrentLevels().get(gallery - 78101);
        host.getPosition().set(level.center());
        current.tick();
        int gate = assertGate().getId();
        host.sent.clear();
        gateInvoke(
                avatar.getId(),
                gate,
                1,
                0,
                modifier(Utils.abilityHash("SceneObj_Air_OceanCurrent_Entrance"), 2, 0));
        var team = message(24665);
        assertEquals(150994951, number(team, 9));
        assertEquals(
                Integer.toUnsignedLong(Utils.abilityHash("SGV_ActivityAirCurrent")), number(team, 6));
        assertEquals(1f, Float.intBitsToFloat(team.getField(11).getFixed32List().get(0)));
        for (String suffix : List.of("", "_ShootBullet01", "_ShootBullet02")) {
            int hash = Utils.abilityHash("ActivityAbility_OceanCurrent_Shoot_V4_8_Air" + suffix);
            assertEquals(
                    1,
                    avatar.getAbilityControlBlock().getAbilityEmbryoListList().stream()
                            .filter(e -> e.getAbilityNameHash() == hash)
                            .count());
        }
        var info = child(message(2993), 4);
        assertEquals(gallery, number(info, 4));
        var board = child(info, 9);
        assertEquals(1, number(board, 11));
        assertEquals(List.of(40803000L, 40803001L, 40803002L), board.getField(3).getVarintList());
        assertEquals(3, board.getField(9).getLengthDelimitedList().size());
        var line = UnknownFieldSet.parseFrom(board.getField(9).getLengthDelimitedList().get(2));
        assertEquals(40803002, number(line, 8));
        assertEquals(1, line.getField(11).getLengthDelimitedList().size());
        scoreKey = line.getField(11).getLengthDelimitedList().get(0).toStringUtf8();
        activeGallery = gallery;
        assertEquals(
                1, board.getField(1).getLengthDelimitedList().size(), "missing scoreboard for #1#");
        assertEquals(0, boardValue(child(board, 1)));
        assertTrue(targets().isEmpty());
        avatar.setMotionState(MotionState.MOTION_STATE_OCEAN_CURRENT);
        host.sent.clear();
        current.tick();
        assertFalse(targets().isEmpty());
        for (var target : targets()) {
            assertFalse(target.isInteractEnabled());
            assertEquals(level.groupId(), target.getGroupId());
            assertEquals(5001, target.getCampId());
        }
        host.sent.clear();
    }

    private List<EntityGadget> targets() {
        return scene.getEntities().values().stream()
                .filter(EntityGadget.class::isInstance)
                .map(EntityGadget.class::cast)
                .filter(g -> templates.containsKey(g.getGadgetId()))
                .sorted(Comparator.comparingInt(EntityGadget::getConfigId))
                .toList();
    }

    private static UnknownFieldSet scalarValue(String name, float value) {
        var key = UnknownFieldSet.newBuilder().mergeVarintField(2, Utils.abilityHash(name)).build();
        return UnknownFieldSet.newBuilder()
                .mergeLengthDelimitedField(1, key.toByteString())
                .addField(
                        3,
                        UnknownFieldSet.Field.newBuilder().addFixed32(Float.floatToIntBits(value)).build())
                .build();
    }

    private void scalar(int id, String name, float value) {
        gateInvoke(id, 0, 7, 0, scalarValue(name, value));
    }

    // The client resolves the first text parameter as a scoreboard key, then uses
    // that board's current value for #1#. Its refresh list must include the visible row.
    private int boardValue(UnknownFieldSet value) {
        assertFalse(scoreKey.isBlank());
        assertEquals(scoreKey, value.getField(1).getLengthDelimitedList().get(0).toStringUtf8());
        assertEquals(0, number(value, 6));
        assertEquals(List.of(40803002L), value.getField(8).getVarintList());
        assertEquals(1, value.getField(1411).getLengthDelimitedList().size());
        assertTrue(value.getField(1411).getLengthDelimitedList().get(0).isEmpty());
        return Math.toIntExact(number(value, 4));
    }

    private int score() throws Exception {
        var update = message(20458);
        assertEquals(activeGallery, number(update, 9));
        assertTrue(host.sent.stream().noneMatch(p -> p.getOpcode() == 6378));
        return boardValue(child(update, 3));
    }

    @ParameterizedTest
    @CsvSource({"78101", "78102", "78103"})
    void visibleScoreFollowsTheSameBoardFromZeroThroughHitAndPenalty(int gallery) throws Exception {
        beginFlight(gallery);
        var first = targets().get(0);
        scalar(first.getId(), "GV_HitCount", 1);
        assertEquals(50, score());
        // The first wave can be a single target. Move forward to load the next wave.
        host.getPosition().set(first.getPosition());
        current.tick();
        host.sent.clear();
        var other = targets().get(0);
        host.getPosition().set(other.getPosition());
        scalar(other.getId(), "GV_Dead", 2);
        assertEquals(0, score());
        host.sent.clear();
        scalar(other.getId(), "GV_Dead", 1);
        assertTrue(host.sent.isEmpty());
    }

    @ParameterizedTest
    @CsvSource({"78101,2900", "78102,3900", "78103,5150"})
    void flyShootFinishAndPersistAllThreeCourses(int gallery, int expected) throws Exception {
        var base = avatar.getAbilityControlBlock();
        beginFlight(gallery);
        var waves =
                JsonParser.parseString(
                                Files.readString(Path.of("src/main/resources/proto48/boreal-flurry.json")))
                        .getAsJsonObject()
                        .getAsJsonArray(Integer.toString(gallery));
        int index = 0;
        for (var row : waves) {
            host.getPosition().set(JSON.fromJson(row, Position.class));
            current.tick();
            int wave = index++;
            var active = targets().stream().filter(t -> (t.getConfigId() - 90000) / 4 == wave).toList();
            assertEquals(row.getAsJsonObject().get("pattern").getAsString().length(), active.size());
            assertTrue(targets().size() <= 15);

            for (var t : active) {
                if (t.getGadgetId() == 70291205) scalar(t.getId(), "GV_HitCount", 1);
            }
            for (var t : active) {
                if (t.getGadgetId() == 70291204) continue;
                gateInvoke(
                        t.getId(), 0, 1, 0, modifier(Utils.abilityHash("Bullet_OceanCurrent_Laser"), 0, 0));
                scalar(t.getId(), "GV_Dead", 1);
                gateInvoke(
                        t.getId(), 0, 11, 0, UnknownFieldSet.newBuilder().mergeVarintField(1, 1).build());
            }
        }
        assertTrue(progress.getFairyTalesCurrentScores(2032001).isEmpty());
        host.sent.clear();
        var end =
                JsonParser.parseString(
                                Files.readString(Path.of("src/main/resources/proto48/fairy-tales-levels.json")))
                        .getAsJsonObject()
                        .getAsJsonArray("current")
                        .get(gallery - 78101)
                        .getAsJsonObject()
                        .get("end");
        host.getPosition().set(JSON.fromJson(end, Position.class));
        current.tick();
        var result = message(7492);
        assertEquals(1, number(result, 5));
        assertEquals(gallery - 78100, number(result, 7));
        assertEquals(expected, number(result, 9));
        assertEquals(1, number(result, 15));
        assertEquals(9, number(message(988), 12));
        assertEquals(0, message(24665).getField(11).getFixed32List().size());
        assertEquals(base, avatar.getAbilityControlBlock());
        assertTrue(targets().isEmpty());
        assertEquals(Map.of(gallery - 78100, expected), progress.getFairyTalesCurrentScores(2032001));
        var activity = child(message(29870), 11);
        assertFalse(activity.hasField(60005));
        var detail = child(activity, 1128);
        var level =
                UnknownFieldSet.parseFrom(detail.getField(1).getLengthDelimitedList().get(gallery - 78101));
        assertEquals(1, number(level, 2));
        assertEquals(expected, number(level, 7));
        assertEquals(1, ((SavedActivityV64) progress).saves);
    }

    @Test
    void effectsMissesAndCollisionsCannotGrantExtraPoints() throws Exception {
        beginFlight(78101);
        var first = targets().get(0);
        int id = first.getId();
        gateInvoke(id, 0, 1, 0, modifier(Utils.abilityHash(first.getGadgetData().getJsonName()), 0, 0));
        scalar(id, "GV_4_8_OceanCurrent_Target", 1);
        scalar(id, "GV_Dead", 2);
        scalar(id, "GV_HitCount", 0);
        gateInvoke(id, 0, 11, 0, UnknownFieldSet.getDefaultInstance());
        scene.setPaused(true);
        scalar(id, "GV_Dead", 1);
        scene.setPaused(false);
        host.getPosition().addX(110);
        scalar(id, "GV_HitCount", 1);
        host.getPosition().set(first.getPosition());
        assertTrue(host.sent.stream().noneMatch(p -> p.getOpcode() == 20458 || p.getOpcode() == 6378));
        gateInvoke(id, 0, 11, 0, UnknownFieldSet.newBuilder().mergeVarintField(1, 1).build());
        scalar(id, "GV_Dead", 1);
        assertEquals(50, score());
        current.tick();
        for (var t : targets().stream().limit(2).toList()) {
            host.sent.clear();
            host.getPosition().set(t.getPosition());
            scalar(t.getId(), "GV_Dead", 2);
            scalar(t.getId(), "GV_HitCount", 1);
            assertEquals(0, score());
        }
        scene.removePlayer(host);
        assertTrue(targets().isEmpty());
        assertEquals(0, ((SavedActivityV64) progress).saves);
        assertTrue(host.sent.stream().noneMatch(p -> p.getOpcode() == 7492));
    }

    @Test
    void teleportingToEndCannotSettle() throws Exception {
        beginFlight(78101);
        scalar(targets().get(0).getId(), "GV_HitCount", 1);
        assertEquals(50, score());
        host.getPosition().set(55.1f, 455.76f, -519.61f);
        current.tick();
        assertTrue(targets().isEmpty());
        assertEquals(0, ((SavedActivityV64) progress).saves);
        assertTrue(host.sent.stream().noneMatch(p -> p.getOpcode() == 7492));
    }

    @Test
    void failedEntryAwayFromTheGateDoesNotBlockAnotherLevel() throws Exception {
        current.tick();
        interact(assertGate().getId(), GATE);
        host.getPosition().set(251.8f, 391, 311.5f);
        for (int tick = 0; tick < 12; tick++) current.tick();
        assertEquals(6, number(message(988), 12));
        assertEquals(610002005, assertGate().getGroupId());
        assertEquals(0, ((SavedActivityV64) progress).saves);
    }

    @Test
    void removedAvatarEndsFlightAndClearsTargets() throws Exception {
        beginFlight(78101);
        int id = targets().get(0).getId();
        scene.getEntities().remove(avatar.getId());
        scalar(id, "GV_HitCount", 1);
        current.tick();
        assertTrue(targets().isEmpty());
        assertEquals(4, number(message(988), 12));
        assertTrue(
                host.sent.stream()
                        .noneMatch(
                                p -> p.getOpcode() == 20458 || p.getOpcode() == 6378 || p.getOpcode() == 7492));
        assertTrue(progress.getFairyTalesCurrentScores(2032001).isEmpty());
    }

    @Test
    void quickShotCannotBreakChargedTargetOrScoreTwice() throws Exception {
        beginFlight(78102);
        var waves =
                JsonParser.parseString(
                                Files.readString(Path.of("src/main/resources/proto48/boreal-flurry.json")))
                        .getAsJsonObject()
                        .getAsJsonArray("78102");
        host.getPosition().set(JSON.fromJson(waves.get(1), Position.class));
        current.tick();
        var charged =
                targets().stream().filter(e -> e.getGadgetId() == 70291192).findFirst().orElseThrow();
        int id = charged.getId();
        gateInvoke(id, 0, 1, 0, modifier(Utils.abilityHash("Bullet_OceanCurrent"), 0, 0));
        gateInvoke(id, 0, 1, 0, modifier(Utils.abilityHash("Bullet_OceanCurrent"), 1, 0));
        assertTrue(host.sent.stream().noneMatch(p -> p.getOpcode() == 20458 || p.getOpcode() == 6378));
        assertSame(charged, scene.getEntities().get(id));
        gateInvoke(id, 0, 1, 0, modifier(Utils.abilityHash("Bullet_OceanCurrent_Laser"), 0, 0));
        scalar(id, "GV_HitCount", 1);
        assertEquals(100, score());
        assertFalse(scene.getEntities().containsKey(id));
    }

    @Test
    void scheduleChangeClearsTargetsAndRejectsStaleHits() throws Exception {
        beginFlight(78102);
        int id = targets().get(0).getId();
        schedule.setScheduleId(2032002);
        scalar(id, "GV_HitCount", 1);
        current.tick();
        assertTrue(targets().isEmpty());
        assertEquals(12, number(message(988), 12));
        assertTrue(host.sent.stream().noneMatch(p -> p.getOpcode() == 20458 || p.getOpcode() == 6378));
        assertEquals(0, ((SavedActivityV64) progress).saves);
    }
}
