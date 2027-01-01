package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.FairyTalesCombatProtocolTest.*;
import static io.grasscutter.protocol48.RoleCombatEntryProtocolTest.vector;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.data.*;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.data.excels.avatar.*;
import emu.grasscutter.data.excels.scene.SceneData;
import emu.grasscutter.game.activity.FairyTalesCombat48;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.dungeons.DungeonSystem;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.FightProperty;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.ActivityInfoOuterClass.ActivityInfo;
import emu.grasscutter.net.proto.PlayerEnterSceneInfoNotifyOuterClass.PlayerEnterSceneInfoNotify;
import emu.grasscutter.net.proto.SceneEntityAppearNotifyOuterClass.SceneEntityAppearNotify;
import emu.grasscutter.net.proto.SceneTeamUpdateNotifyOuterClass.SceneTeamUpdateNotify;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.net.proto.CombatInvocationsNotifyOuterClass.CombatInvocationsNotify;
import emu.grasscutter.net.proto.CombatInvokeEntryOuterClass.CombatInvokeEntry;
import emu.grasscutter.net.proto.CombatTypeArgumentOuterClass.CombatTypeArgument;
import emu.grasscutter.net.proto.EntityMoveInfoOuterClass.EntityMoveInfo;
import emu.grasscutter.net.proto.MotionInfoOuterClass.MotionInfo;
import emu.grasscutter.net.proto.MotionStateOuterClass.MotionState;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.net.proto48.SceneHandshake48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.HandlerCombatInvocationsNotify;
import emu.grasscutter.server.packet.send.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.IntPredicate;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Exercise the real World transfer, Scene avatar creation and spawn, including a different leader. */
class FairyTalesSceneV141Test {
    private static final List<Runnable> restore = new ArrayList<>();
    private static final Set<Integer> ids = Set.of(A, B, C, 10000014);

    static <T extends GameResource> void load(String name, Class<T> type, Map<Integer,T> table,
            IntPredicate include) throws Exception {
        var path = Path.of("resources/ExcelBinOutput", name + "ExcelConfigData.json");
        for (var row : JsonParser.parseString(Files.readString(path)).getAsJsonArray()) {
            var value = JSON.fromJson(row, type);
            int id = value.getId();
            if (!include.test(id)) continue;
            value.onLoad();
            var old = table.put(id, value);
            restore.add(() -> { if (old == null) table.remove(id); else table.put(id, old); });
        }
    }

    @BeforeAll static void data() throws Exception {
        FairyTalesCombatProtocolTest.resources();
        load("Scene", SceneData.class, GameData.getSceneDataMap(), id -> id == 100);
        load("AvatarCurve", AvatarCurveData.class, GameData.getAvatarCurveDataMap(), id -> true);
        load("AvatarSkill", AvatarSkillData.class, GameData.getAvatarSkillDataMap(), id -> true);
        load("AvatarSkillDepot", AvatarSkillDepotData.class, GameData.getAvatarSkillDepotDataMap(),
                id -> ids.contains(10000000 + id / 100));
        load("Avatar", AvatarData.class, GameData.getAvatarDataMap(), ids::contains);
        load("Weapon", ItemData.class, GameData.getItemDataMap(), Set.of(15101,13101,14101)::contains);
        for (int i = 9113; i <= 9116; i++) {
            var dungeon = JSON.fromJson(JSON.toJson(GameData.getDungeonDataMap().get(i)),
                    RoleCombatEntryProtocolTest.TestDungeon.class);
            int scene = dungeon.getSceneId();
            String lua = Files.readString(Path.of("resources/Scripts/Scene/" + scene + "/scene" + scene + ".lua"));
            dungeon.pos = vector(lua, "born_pos");
            dungeon.rot = vector(lua, "born_rot");
            GameData.getDungeonDataMap().put(i, dungeon);
        }
    }

    @AfterAll static void reset() {
        restore.forEach(Runnable::run);
        restore.clear();
        FairyTalesCombatProtocolTest.restoreResources();
    }

    static class Host extends Player {
        final List<BasePacket> packets = new ArrayList<>();
        final TeamManager team = new TeamManager(this);
        final TestStorage storage = new TestStorage(this);
        TestActivities activity;
        @Override public TeamManager getTeamManager() { return team; }
        @Override public TestStorage getAvatars() { return storage; }
        @Override public TestActivities getActivityManager() { return activity; }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
        @Override public void save() { fail("Unexpected player save"); }
    }

    static class Session extends GameSession {
        Session() { super(null); }
        @Override public void send(BasePacket packet) { getPlayer().sendPacket(packet); }
    }

    static class Scripts extends RechargeEntryProtocolTest.TestScripts {
        @Override public java.util.concurrent.Future<?> callEvent(emu.grasscutter.scripts.data.ScriptArgs args) {
            return java.util.concurrent.CompletableFuture.completedFuture(null);
        }
    }

    static class Room extends Scene {
        Room() { super(null, null); }
        @Override public void saveGroups() {}
        @Override public void broadcastPacket(BasePacket packet) { getPlayers().forEach(p -> p.sendPacket(packet)); }
    }

    static class Realm extends World {
        Map<Integer,Room> rooms;
        boolean reject;
        Realm() { super(null); }
        @Override public boolean transferPlayerToScene(Player p, emu.grasscutter.game.world.data.TeleportProperties props) {
            return !reject && super.transferPlayerToScene(p, props);
        }
        @Override public void queueTransferPlayerToScene(Player p, int id, Position pos, int delay) {
            assertTrue(transferPlayerToScene(p, id, pos));
        }
        @Override public Room getSceneById(int id) {
            // World resets this flag after each transfer. Keep the in-memory fixtures for re-entry.
            var room = rooms.get(id);
            room.setDontDestroyWhenEmpty(true);
            return room;
        }
        @Override public int getLevelEntityId() { return 0x0b000001; }
        @Override public void broadcastPacket(BasePacket packet) { getHost().sendPacket(packet); }
    }

    final SceneHandshake48 handshake = new SceneHandshake48();
    Host host;
    Realm realm;
    boolean oldQuesting;

    @BeforeEach void setupScene() throws Exception {
        oldQuesting = emu.grasscutter.config.Configuration.GAME_OPTIONS.questing.enabled;
        emu.grasscutter.config.Configuration.GAME_OPTIONS.questing.enabled = false;
        host = new Host();
        host.setUid(3210);
        set(host, Player.class, "nickname", "Test");
        set(host, Player.class, "signature", "");
        set(host, Player.class, "staminaManager", allocate(PhotoSwimCombatProtocolTest.TestStamina.class));
        var session = allocate(Session.class);
        var server = allocate(GameServer.class);
        set(server, GameServer.class, "worldDataSystem", allocate(WorldDataSystem.class));
        set(session, GameSession.class, "server", server);
        set(session, GameSession.class, "player", host);
        host.setSession(session);
        host.activity = allocate(TestActivities.class);
        host.activity.available = true;
        host.activity.info = ActivityInfo.newBuilder().setActivityId(2032).setActivityType(4802)
                .setScheduleId(2032001).setBeginTime(1546272000).setEndTime(2100000000).build();
        realm = allocate(Realm.class);
        set(realm, World.class, "host", host);
        set(realm, World.class, "players", List.of(host));
        realm.rooms = new HashMap<>();
        for (int id : List.of(100,47817,47818,47819,47820)) {
            var room = allocate(Room.class);
            set(room, Scene.class, "sceneData", GameData.getSceneDataMap().get(id));
            set(room, Scene.class, "world", realm);
            set(room, Scene.class, "players", new ArrayList<Player>());
            set(room, Scene.class, "entities", new HashMap<Integer,GameEntity>());
            set(room, Scene.class, "weaponEntities", new HashMap<Integer,GameEntity>());
            set(room, Scene.class, "scriptManager", allocate(Scripts.class));
            set(room, Scene.class, "afterHostInitCallbacks", new ArrayList<Runnable>());
            set(room, Scene.class, "npcBornEntrySet", new HashSet<>());
            realm.rooms.put(id, room);
        }
        host.setWorld(realm);
        host.team.setEntity(allocate(EntityTeam.class));
        set(host.team.getEntity(), GameEntity.class, "id", 0x09000001);
        for (int id : ids) {
            var avatar = new Avatar(id) { @Override public void save() {} };
            avatar.setOwner(host);
            var weapon = new GameItem(id == C ? 13101 : id == 10000014 ? 14101 : 15101);
            weapon.setOwner(host);
            avatar.getEquips().put(weapon.getEquipSlot(), weapon);
            host.storage.values.put(id, avatar);
        }
        host.team.getCurrentTeamInfo().getAvatars().addAll(List.of(A,B));
        host.team.setCurrentCharacterIndex(1);
        realm.getSceneById(100).addPlayer(host);
        host.getScene().spawnPlayer(host);
        host.packets.clear();
    }

    @AfterEach void resetOptions() {
        emu.grasscutter.config.Configuration.GAME_OPTIONS.questing.enabled = oldQuesting;
    }

    int enter(int level, int... first) throws Exception {
        var req = new FairyTalesCombatProtocolTest().request(level, 3, first, new int[]{B,C});
        return FairyTalesCombat48.enter(host, allocate(DungeonSystem.class),
                UnknownFieldSet.parseFrom(req.toByteArray()));
    }

    void stage(int opcode, int field) throws Exception {
        var token = UnknownFieldSet.Field.newBuilder().addVarint(host.getEnterSceneToken()).build();
        var payload = UnknownFieldSet.newBuilder().addField(field, token).build().toByteArray();
        handshake.handle(host.getSession(), opcode, new byte[0], payload);
    }

    BasePacket only(Class<? extends BasePacket> type) {
        var packets = host.packets.stream().filter(type::isInstance).toList();
        assertEquals(1, packets.size(), type.getSimpleName());
        return packets.get(0);
    }

    void runForward(EntityAvatar avatar) throws Exception {
        var pos = host.getPosition().clone().add(new Position(1,0,0));
        var motion = MotionInfo.newBuilder().setPos(pos.toProto()).setState(MotionState.MOTION_STATE_RUN);
        var move = EntityMoveInfo.newBuilder().setEntityId(avatar.getId()).setMotionInfo(motion).build();
        var entry = CombatInvokeEntry.newBuilder()
                .setArgumentType(CombatTypeArgument.COMBAT_TYPE_ARGUMENT_ENTITY_MOVE)
                .setCombatData(com.google.protobuf.ByteString.copyFrom(
                        Protocol48.outbound("EntityMoveInfo", move.toByteArray())));
        var packet = CombatInvocationsNotify.newBuilder().addInvokeList(entry).build();
        new HandlerCombatInvocationsNotify().handle(host.getSession(), new byte[0], packet.toByteArray());
        assertTrue(pos.equal3d(host.getPosition()));
        assertEquals(MotionState.MOTION_STATE_RUN, avatar.getMotionState());
    }

    byte[] wire(BasePacket packet) throws Exception {
        var out = Protocol48.outbound(packet);
        assertNotNull(out);
        return Protocol48.inbound(packet.getClass().getSimpleName().substring(6), out.getData());
    }

    @ParameterizedTest @ValueSource(ints = {1,2,3,4})
    void firstTeamSpawnsOnceAfterInitAndCanSwitch(int level) throws Exception {
        assertEquals(0, enter(level, C, A));
        var scene = host.getScene();
        var team = host.team;
        var leader = team.getCurrentAvatarEntity();
        assertEquals(47816 + level, scene.getId());
        assertEquals(List.of(C,A), team.getActiveTeam().stream().map(EntityAvatar::getEntityTypeId).toList());
        assertTrue(host.packets.stream().noneMatch(p -> p instanceof PacketSceneEntityAppearNotify
                || p instanceof PacketSceneEntityDisappearNotify || p instanceof PacketSceneTeamUpdateNotify),
                () -> "Before INIT: " + host.packets.stream().map(p -> p.getClass().getSimpleName()).toList());
        assertTrue(scene.getEntities().isEmpty());
        assertEquals(C, leader.getEntityTypeId());
        assertEquals(2, scene.getWeaponEntities().size());
        stage(2166, 11);
        stage(22854, 8);
        assertEquals(Player.SceneLoadState.INIT, host.getSceneLoadState());
        assertTrue(scene.getEntities().isEmpty());
        var info = PlayerEnterSceneInfoNotify.parseFrom(wire(only(PacketPlayerEnterSceneInfoNotify.class)));
        var party = SceneTeamUpdateNotify.parseFrom(wire(only(PacketSceneTeamUpdateNotify.class)));
        assertEquals(leader.getId(), info.getCurAvatarEntityId());
        assertEquals(2, info.getAvatarEnterInfoCount());
        assertEquals(2, party.getSceneTeamAvatarListCount());
        for (int i=0; i<2; i++) {
            var actor = team.getActiveTeam().get(i);
            var entry = info.getAvatarEnterInfo(i);
            var slot = party.getSceneTeamAvatarList(i);
            assertEquals(actor.getId(), slot.getEntityId());
            assertEquals(actor.getId(), entry.getAvatarEntityId());
            assertEquals(actor.getAvatar().getGuid(), slot.getAvatarGuid());
            assertEquals(slot.getAvatarGuid(), entry.getAvatarGuid());
            assertEquals(actor.getWeaponEntityId(), entry.getWeaponEntityId());
            assertEquals(entry.getWeaponEntityId(), slot.getWeaponEntityId());
            assertEquals(i == 0, slot.getIsPlayerCurAvatar());
            assertEquals(i == 0, slot.getIsOnScene());
            assertEquals(actor.getAvatar().getSkillDepotId(), slot.getSceneEntityInfo().getAvatar().getSkillDepotId());
            assertTrue(slot.getAbilityControlBlock().getAbilityEmbryoListCount() > 0);
        }
        host.packets.clear();
        stage(3164, 13);
        stage(3164, 13);
        assertEquals(Player.SceneLoadState.LOADED, host.getSceneLoadState());
        var appearances = new ArrayList<SceneEntityAppearNotify>();
        for (var packet : host.packets) {
            if (packet instanceof PacketSceneEntityAppearNotify) {
                var msg = SceneEntityAppearNotify.parseFrom(wire(packet));
                if (msg.getEntityListList().stream().anyMatch(e -> e.hasAvatar())) appearances.add(msg);
            }
        }
        assertEquals(1, appearances.size());
        var appear = appearances.get(0);
        assertEquals(VisionType.VISION_TYPE_BORN, appear.getAppearType());
        assertEquals(leader.getId(), appear.getEntityList(0).getEntityId());
        assertEquals(C, appear.getEntityList(0).getAvatar().getAvatarId());
        runForward(leader);
        team.changeAvatar(host.storage.getAvatarById(A).getGuid());
        assertEquals(A, team.getCurrentAvatarEntity().getEntityTypeId());
        assertTrue(scene.isInScene(team.getCurrentAvatarEntity()));
        assertFalse(scene.isInScene(leader));
        runForward(team.getCurrentAvatarEntity());
    }

    @Test void overlappingLeaderUsesFirstSlotAndReturnsToSavedSlot() throws Exception {
        assertEquals(0, enter(1, A, B));
        assertEquals(A, host.team.getCurrentAvatarEntity().getEntityTypeId());
        host.getScene().spawnPlayer(host);
        assertTrue(realm.transferPlayerToScene(host, 100, new Position(1,2,3)));
        assertSame(host.team.getCurrentSinglePlayerTeamInfo(), host.team.getCurrentTeamInfo());
        assertEquals(B, host.team.getCurrentAvatarEntity().getEntityTypeId());
    }

    @Test void soloTeamGetsNormalAppearanceOnDone() throws Exception {
        assertEquals(0, enter(4, C));
        stage(2166, 11);
        stage(22854, 8);
        host.packets.clear();
        stage(3164, 13);
        for (var packet : host.packets) {
            if (packet instanceof PacketSceneEntityAppearNotify) {
                var appear = SceneEntityAppearNotify.parseFrom(wire(packet));
                if (appear.getAppearType() == VisionType.VISION_TYPE_BORN) {
                    assertEquals(C, appear.getEntityList(0).getAvatar().getAvatarId());
                    return;
                }
            }
        }
        fail("DONE did not spawn the selected avatar");
    }

    @Test void cancelledEntryAndExitPreserveTheCurrentPartyAndAllowRetry() throws Exception {
        var original = host.team.getCurrentAvatarEntity();
        var source = host.getScene();
        realm.reject = true;
        assertNotEquals(0, enter(2, C));
        assertSame(original, host.team.getCurrentAvatarEntity());
        assertTrue(source.isInScene(original));
        assertTrue(host.packets.isEmpty());
        realm.reject = false;
        assertEquals(0, enter(2, C));
        var current = host.team.getCurrentAvatarEntity();
        realm.reject = true;
        assertFalse(realm.transferPlayerToScene(host, 100, new Position(1,2,3)));
        assertSame(current, host.team.getCurrentAvatarEntity());
        assertEquals(List.of(C), host.team.getCurrentTeamInfo().getAvatars());
    }

    @Test void fullPartyCanQuitAndReenterWithoutChangingWorldTeam() throws Exception {
        assertEquals(0, enter(1, C, A, 10000014, B));
        var scene = host.getScene();
        assertEquals(4, host.team.getActiveTeam().size());
        assertFalse(host.team.getTeamResonances().isEmpty());
        scene.spawnPlayer(host);
        host.team.changeAvatar(host.storage.getAvatarById(10000014).getGuid());
        assertEquals(2, host.team.getCurrentCharacterIndex());
        host.packets.clear();
        allocate(DungeonSystem.class).exitDungeon(host);
        assertEquals(100, host.getSceneId());
        assertEquals(List.of(A,B), host.team.getCurrentTeamInfo().getAvatars());
        assertEquals(B, host.team.getCurrentAvatarEntity().getEntityTypeId());
        assertTrue(host.team.getTeamResonances().isEmpty());
        assertTrue(host.packets.stream().noneMatch(p -> p instanceof PacketSceneEntityAppearNotify));
        assertEquals(0, enter(3, A));
        assertEquals(A, host.team.getCurrentAvatarEntity().getEntityTypeId());
    }

    @Test void wipedPartyRecoversOneLivingLeaderBeforeInit() throws Exception {
        host.storage.getAvatarById(C).setFightProperty(FightProperty.FIGHT_PROP_CUR_HP, 0f);
        assertEquals(0, enter(2, C));
        var leader = host.team.getCurrentAvatarEntity();
        assertTrue(leader.isAlive());
        assertTrue(leader.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP) > 0);
        assertTrue(host.getScene().getEntities().isEmpty());
    }

    @Test void defeatedLeaderUsesFirstLivingMember() throws Exception {
        host.storage.getAvatarById(C).setFightProperty(FightProperty.FIGHT_PROP_CUR_HP, 0f);
        assertEquals(0, enter(2, C, A));
        assertEquals(A, host.team.getCurrentAvatarEntity().getEntityTypeId());
        assertTrue(host.getScene().getEntities().isEmpty());
    }
}
