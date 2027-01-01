package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.FairyTalesCombatProtocolTest.*;
import static io.grasscutter.protocol48.FairyTalesSceneV141Test.load;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.config.ConfigGlobalCombat;
import emu.grasscutter.data.excels.GadgetData;
import emu.grasscutter.data.excels.MonsterAffixData;
import emu.grasscutter.data.excels.monster.*;
import emu.grasscutter.game.activity.FairyTalesCombat48;
import emu.grasscutter.game.battlepass.BattlePassManager;
import emu.grasscutter.game.dungeons.DungeonSystem;
import emu.grasscutter.game.dungeons.handlers.DungeonBaseHandler;
import emu.grasscutter.game.dungeons.pass_condition.ConditionFinishChallenge;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.props.*;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.PacketHandler;
import emu.grasscutter.net.proto.DungeonSettleNotifyOuterClass.DungeonSettleNotify;
import emu.grasscutter.net.proto.SceneEntityAppearNotifyOuterClass.SceneEntityAppearNotify;
import emu.grasscutter.net.proto.SceneTeamUpdateNotifyOuterClass.SceneTeamUpdateNotify;
import emu.grasscutter.net.proto.SelectWorktopOptionRspOuterClass.SelectWorktopOptionRsp;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.scripts.SceneScriptManager;
import emu.grasscutter.scripts.data.*;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Real 4.8 resources, handshake, worktop router, monster death, team replacement and dungeon pass. */
class FairyTalesTrialV142Test {
    private static ConfigGlobalCombat oldCombat;
    private final FairyTalesSceneV141Test fixture = new FairyTalesSceneV141Test();
    private FairyTalesSceneV141Test.Host host;
    private DungeonSystem dungeons;
    private GameServerPacketHandler router;

    @BeforeAll static void data() throws Exception {
        FairyTalesSceneV141Test.data();
        oldCombat = GameData.getConfigGlobalCombat();
        GameData.setConfigGlobalCombat(JSON.fromJson(
                Files.readString(Path.of("resources/BinOutput/Common/ConfigGlobalCombat.json")),
                ConfigGlobalCombat.class));
        load("Gadget", GadgetData.class, GameData.getGadgetDataMap(), id -> id == 70360010);
        load("Material", emu.grasscutter.data.excels.ItemData.class, GameData.getItemDataMap(),
                id -> id == 2024 || id == 201);
        load("MonsterCurve", MonsterCurveData.class, GameData.getMonsterCurveDataMap(),
                Set.of(39, 69, 89)::contains);
        load("MonsterAffix", MonsterAffixData.class, GameData.getMonsterAffixDataMap(), id -> true);
        load("Monster", MonsterData.class, GameData.getMonsterDataMap(),
                Set.of(25010101, 25010201, 25010301, 25010401, 25010701, 25060101,
                        26030101, 26040101, 24060101, 24061201, 24060801, 24061001,
                        24020201, 24020301, 24020401, 24010101, 24010301)::contains);
    }

    @AfterAll static void reset() {
        GameData.setConfigGlobalCombat(oldCombat);
        FairyTalesSceneV141Test.reset();
    }

    static class Activities extends TestActivities {
        @Override public void triggerWatcher(WatcherTriggerType type, String... params) {}
    }

    @BeforeEach void setup() throws Exception {
        fixture.setupScene();
        host = fixture.host;
        host.getPlayerProgress().setPlayer(host);
        var activity = allocate(Activities.class);
        activity.available = true;
        activity.info = host.activity.info;
        host.activity = activity;
        set(host, emu.grasscutter.game.player.Player.class, "battlePassManager", new BattlePassManager() {
            @Override public void triggerMission(WatcherTriggerType type, int param, int progress) {}
        });
        var server = host.getSession().getServer();
        host.getSession().setState(GameSession.SessionState.ACTIVE);
        set(fixture.realm, World.class, "server", server);
        dungeons = allocate(DungeonSystem.class);
        var handlers = new Int2ObjectOpenHashMap<DungeonBaseHandler>();
        set(dungeons, DungeonSystem.class, "passCondHandlers", handlers);
        dungeons.registerHandler(handlers, ConditionFinishChallenge.class);
        set(server, GameServer.class, "dungeonSystem", dungeons);
        router = allocate(GameServerPacketHandler.class);
        set(router, GameServerPacketHandler.class, "handlers", new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerSelectWorktopOptionReq.class);
        router.registerPacketHandler(HandlerPostEnterSceneReq.class);
        for (var room : fixture.realm.rooms.values()) {
            if (room.getId() == 100) continue;
            set(room, Scene.class, "loadedGroups", new HashSet<SceneGroup>());
            set(room, Scene.class, "deadSpawnedEntities", new HashSet<>());
            var scripts = room.getScriptManager();
            var meta = new SceneMeta();
            meta.blocks = new HashMap<>();
            set(scripts, SceneScriptManager.class, "meta", meta);
            set(scripts, SceneScriptManager.class, "scene", room);
            set(scripts, SceneScriptManager.class, "sceneGroupsInstances", new HashMap<>());
            set(scripts, SceneScriptManager.class, "isInit", true);
        }
    }

    @AfterEach void restore() { fixture.resetOptions(); }

    private Scene enter(int level, int difficulty, int[] first, int[] second) throws Exception {
        var request = new FairyTalesCombatProtocolTest().request(level, difficulty, first, second);
        assertEquals(0, FairyTalesCombat48.enter(host, dungeons, UnknownFieldSet.parseFrom(request.toByteArray())));
        return host.getScene();
    }

    private void loadScene() throws Exception {
        fixture.stage(2166, 11);
        fixture.stage(22854, 8);
        assertTrue(host.getScene().getEntities().isEmpty());
        host.packets.clear();
        fixture.stage(3164, 13);
    }

    private List<EntityMonster> monsters() {
        return host.getScene().getEntities().values().stream()
                .filter(EntityMonster.class::isInstance).map(EntityMonster.class::cast).toList();
    }

    private EntityGadget key() {
        var keys = host.getScene().getEntities().values().stream()
                .filter(EntityGadget.class::isInstance).map(EntityGadget.class::cast).toList();
        assertEquals(1, keys.size());
        assertEquals(70360010, keys.get(0).getGadgetId());
        return keys.get(0);
    }

    private void choose(EntityGadget key, int option) throws Exception {
        // Native 4.8 SelectWorktopOptionReq, independent of the server's outbound mapping.
        var request = UnknownFieldSet.newBuilder()
                .addField(12, UnknownFieldSet.Field.newBuilder().addVarint(key.getId()).build())
                .addField(10, UnknownFieldSet.Field.newBuilder().addVarint(option).build()).build();
        router.handle(host.getSession(), 25393, new byte[0], request.toByteArray());
    }

    private void start() throws Exception {
        var key = key();
        host.getPosition().set(key.getPosition());
        host.packets.clear();
        choose(key, 7);
        var response = fixture.only(PacketSelectWorktopOptionRsp.class);
        assertEquals(1747, Protocol48.outbound(response).getOpcode());
        var rsp = SelectWorktopOptionRsp.parseFrom(fixture.wire(response));
        assertEquals(key.getId(), rsp.getGadgetEntityId());
        assertEquals(7, rsp.getOptionId());
        assertFalse(host.getScene().isInScene(key));
        assertTrue(host.getScene().getChallenge().inProgress());
        assertFalse(monsters().isEmpty());
    }

    private void clearWave(int count, int level) throws Exception {
        var scene = host.getScene();
        var wave = monsters();
        assertEquals(count, wave.size());
        var appeared = new HashSet<Integer>();
        for (var packet : host.packets) {
            if (!(packet instanceof PacketSceneEntityAppearNotify)) continue;
            for (var entity : SceneEntityAppearNotify.parseFrom(fixture.wire(packet)).getEntityListList()) {
                if (!entity.hasMonster() || scene.getEntityById(entity.getEntityId()) == null) continue;
                assertTrue(appeared.add(entity.getEntityId()));
                assertEquals(level, entity.getPropListList().stream().filter(p -> p.getType() == 4001)
                        .findFirst().orElseThrow().getPropValue().getIval());
            }
        }
        assertEquals(count, appeared.size());
        for (var monster : wave) {
            assertTrue(monster.isAlive());
            assertEquals(level, monster.getLevel());
            assertEquals(scene.getChallenge().getGroup().id, monster.getGroupId());
            assertTrue(monster.getPosition().computeDistance(new Position(100,
                    scene.getDungeonManager().getDungeonData().getStartPosition().getY(), 100)) < 6);
            var hp = monster.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP);
            int attacker = host.team.getCurrentAvatarEntity().getId();
            monster.damage(hp / 4, attacker, ElementType.None);
            assertTrue(monster.isAlive());
            assertTrue(monster.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP) < hp);
            monster.damage(hp, attacker, ElementType.None);
            assertFalse(scene.isInScene(monster));
            int score = scene.getChallenge().getScore().get();
            scene.getChallenge().onMonsterDeath(monster);
            assertEquals(score, scene.getChallenge().getScore().get());
        }
    }

    @Test void lateScriptInitializationCreatesOneDeviceAfterLoading() throws Exception {
        var scene = enter(2, 1, new int[]{A}, new int[]{B});
        set(scene.getScriptManager(), SceneScriptManager.class, "isInit", false);
        loadScene();
        assertEquals(1, scene.getEntities().size());
        set(scene.getScriptManager(), SceneScriptManager.class, "isInit", true);
        scene.getDungeonManager().updateChallengeObjects();
        var device = key();
        scene.getDungeonManager().ensureFairyTrial();
        assertSame(device, key());
        assertTrue(device.isAlive());
    }

    @Test void existingScriptedKeyTakesPriority() throws Exception {
        var scene = enter(3, 2, new int[]{A}, new int[]{B});
        var group = SceneGroup.of(247819001);
        group.setLoaded(true);
        var key = new SceneGadget();
        key.gadget_id = 70360010;
        group.gadgets = Map.of(1, key);
        var block = new SceneBlock();
        block.setLoaded(true);
        block.groups = Map.of(group.id, group);
        scene.getScriptManager().getBlocks().put(47819, block);
        loadScene();
        assertEquals(1, scene.getEntities().size());
        assertTrue(scene.isInScene(host.team.getCurrentAvatarEntity()));
    }

    @Test void rejectedRetryPreservesSecondHalfAndAcceptedRetryRestartsFirstHalf() throws Exception {
        var scene = enter(4, 2, new int[]{C}, new int[]{A,B});
        loadScene();
        start();
        clearWave(3, 69);
        var battle = scene.getChallenge();
        var wave = monsters();
        fixture.realm.reject = true;
        dungeons.restartDungeon(host);
        assertSame(battle, scene.getChallenge());
        assertEquals(wave, monsters());
        assertEquals(List.of(A,B), host.team.getCurrentTeamInfo().getAvatars());
        fixture.realm.reject = false;
        dungeons.restartDungeon(host);
        assertNull(scene.getChallenge());
        assertFalse(battle.inProgress());
        assertTrue(monsters().isEmpty());
        assertEquals(100, scene.getPrevScene());
        assertEquals(25, scene.getPrevScenePoint());
        assertEquals(0, scene.getKilledMonsterCount());
        assertEquals(List.of(C), host.team.getCurrentTeamInfo().getAvatars());
        loadScene();
        start();
        scene.getChallenge().onMonsterDeath(wave.get(0));
        assertEquals(0, scene.getChallenge().getScore().get());
        clearWave(3, 69);
        clearWave(2, 69);
        fixture.only(PacketDungeonSettleNotify.class);
        dungeons.restartDungeon(host);
        loadScene();
        assertFalse(scene.getDungeonManager().isFinishedSuccessfully());
        start();
        assertEquals(3, monsters().size());
    }

    @Test void retryCleansUncollectedParticlesAndDoesNotPinTheScene() throws Exception {
        var scene = enter(2, 1, new int[]{C}, new int[]{A});
        loadScene();
        start();
        scene.setDontDestroyWhenEmpty(false);
        var particle = new EntityItem(scene, host, GameData.getItemDataMap().get(2024), host.getPosition(), 1);
        scene.addEntity(particle);
        dungeons.restartDungeon(host);
        assertFalse(scene.isDontDestroyWhenEmpty());
        assertFalse(scene.isInScene(particle));
        loadScene();
        assertNotNull(key());
    }

    @Test void failedAttemptRemovesParticlesWithoutRemovingOtherItems() throws Exception {
        var scene = enter(1, 1, new int[]{A}, new int[]{B});
        loadScene();
        start();
        var particle = new EntityItem(scene, host, GameData.getItemDataMap().get(2024), host.getPosition(), 1);
        var unrelated = new EntityItem(scene, host, GameData.getItemDataMap().get(201), host.getPosition(), 1);
        scene.addEntities(List.of(particle, unrelated));
        scene.getChallenge().fail();
        assertFalse(scene.isInScene(particle));
        assertTrue(scene.isInScene(unrelated));
        assertNotNull(key());
    }

    @Test void failureResetsBothWavesAndRestoresKey() throws Exception {
        var scene = enter(2, 3, new int[]{A}, new int[]{B});
        loadScene();
        var previous = key();
        start();
        clearWave(2, 89);
        scene.getChallenge().fail();
        assertTrue(monsters().isEmpty());
        assertNotSame(previous, key());
        assertNull(scene.getChallenge());
        assertEquals(A, host.team.getCurrentAvatarEntity().getEntityTypeId());
        assertFalse(scene.getDungeonManager().isFinishedSuccessfully());
        assertTrue(host.packets.stream().noneMatch(PacketDungeonSettleNotify.class::isInstance));
        choose(previous, 7);
        assertNull(scene.getChallenge());
        start();
        assertEquals(2, monsters().size());
        assertEquals(0, scene.getChallenge().getScore().get());
    }

    @Test void sharedLeaderStaysControllableAndEarlyExitClearsOnlyTrialEntities() throws Exception {
        var scene = enter(1, 1, new int[]{C,A}, new int[]{C,B});
        loadScene();
        var leader = host.team.getCurrentAvatarEntity();
        start();
        clearWave(4, 39);
        assertSame(leader, host.team.getCurrentAvatarEntity());
        assertTrue(scene.isInScene(leader));
        assertEquals(List.of(C,B), host.team.getCurrentTeamInfo().getAvatars());
        fixture.runForward(leader);
        host.team.changeAvatar(host.storage.getAvatarById(B).getGuid());
        fixture.runForward(host.team.getCurrentAvatarEntity());
        var battle = scene.getChallenge();
        dungeons.exitDungeon(host);
        assertFalse(battle.inProgress());
        assertTrue(scene.getEntities().isEmpty());
        assertNull(scene.getChallenge());
        assertEquals(100, host.getSceneId());
        assertEquals(List.of(A,B), host.team.getCurrentTeamInfo().getAvatars());
        assertEquals(B, host.team.getCurrentAvatarEntity().getEntityTypeId());
        assertFalse(host.getPlayerProgress().getCompletedDungeons().contains(9113));
    }

    @Test void defeatedSecondLeaderUsesNextLivingCharacter() throws Exception {
        var scene = enter(2, 2, new int[]{C}, new int[]{A,B});
        loadScene();
        start();
        host.storage.getAvatarById(A).setFightProperty(FightProperty.FIGHT_PROP_CUR_HP, 0f);
        clearWave(2, 69);
        assertEquals(B, host.team.getCurrentAvatarEntity().getEntityTypeId());
        assertTrue(scene.isInScene(host.team.getCurrentAvatarEntity()));
        fixture.runForward(host.team.getCurrentAvatarEntity());
    }

    @ParameterizedTest
    @CsvSource({"1,1,39,4,3", "1,2,69,4,3", "1,3,89,4,3",
                "2,1,39,2,2", "2,2,69,2,2", "2,3,89,2,2",
                "3,1,39,3,2", "3,2,69,3,2", "3,3,89,3,2",
                "4,1,39,3,2", "4,2,69,3,2", "4,3,89,3,2"})
    void bothTeamsFinishOnce(int level, int difficulty, int monsterLevel, int first, int second) throws Exception {
        var scene = enter(level, difficulty, new int[]{C,A}, new int[]{B,C});
        loadScene();
        var key = key();
        assertTrue(monsters().isEmpty());
        assertEquals(247816001 + 1000 * level, key.getGroupId());
        assertEquals(14.5, key.getPosition().computeDistance(host.getPosition()), .5);
        assertEquals(host.getPosition().getY(), key.getPosition().getY());
        fixture.stage(3164, 13);
        router.handle(host.getSession(), 25078, new byte[0], new byte[0]);
        scene.getDungeonManager().ensureFairyTrial();
        assertSame(key, key());
        int shown = 0;
        for (var packet : host.packets) {
            if (!(packet instanceof PacketSceneEntityAppearNotify)) continue;
            for (var entity : SceneEntityAppearNotify.parseFrom(fixture.wire(packet)).getEntityListList()) {
                if (!entity.hasGadget()) continue;
                assertEquals(key.getId(), entity.getEntityId());
                assertEquals(70360010, entity.getGadget().getGadgetId());
                assertTrue(entity.getGadget().getIsEnableInteract());
                assertEquals(List.of(7), entity.getGadget().getWorktop().getOptionListList());
                shown++;
            }
        }
        assertEquals(1, shown);
        choose(key, 7); // Out of range.
        host.getPosition().set(key.getPosition());
        choose(key, 3);
        assertNull(scene.getChallenge());
        start();
        choose(key, 7); // Duplicate delivery after removal.
        fixture.only(PacketDungeonChallengeBeginNotify.class);
        assertEquals(first + second, scene.getChallenge().getGoal());
        assertEquals(List.of(C,A), host.team.getCurrentTeamInfo().getAvatars());
        clearWave(first, monsterLevel);
        assertEquals(first, scene.getChallenge().getScore().get());
        assertTrue(scene.getChallenge().inProgress());
        assertFalse(scene.getDungeonManager().isFinishedSuccessfully());
        assertTrue(host.packets.stream().noneMatch(PacketDungeonSettleNotify.class::isInstance));
        assertEquals(List.of(B,C), host.team.getCurrentTeamInfo().getAvatars());
        var lineup = SceneTeamUpdateNotify.parseFrom(fixture.wire(fixture.only(PacketSceneTeamUpdateNotify.class)));
        assertEquals(2, lineup.getSceneTeamAvatarListCount());
        assertEquals(B, lineup.getSceneTeamAvatarList(0).getSceneEntityInfo().getAvatar().getAvatarId());
        assertTrue(lineup.getSceneTeamAvatarList(0).getIsOnScene());
        assertTrue(lineup.getSceneTeamAvatarList(0).getAbilityControlBlock().getAbilityEmbryoListCount() > 0);
        assertTrue(scene.isInScene(host.team.getCurrentAvatarEntity()));
        fixture.runForward(host.team.getCurrentAvatarEntity());
        clearWave(second, monsterLevel);
        assertTrue(monsters().isEmpty());
        assertTrue(scene.getChallenge().isSuccess());
        assertEquals(first + second, scene.getChallenge().getScore().get());
        assertTrue(scene.getDungeonManager().isFinishedSuccessfully());
        assertTrue(host.getPlayerProgress().getCompletedDungeons().contains(9112 + level));
        fixture.only(PacketDungeonChallengeFinishNotify.class);
        var settle = DungeonSettleNotify.parseFrom(fixture.wire(fixture.only(PacketDungeonSettleNotify.class)));
        assertTrue(settle.getIsSuccess());
        assertEquals(9112 + level, settle.getDungeonId());
        dungeons.exitDungeon(host);
        assertEquals(100, host.getSceneId());
        assertEquals(List.of(A,B), host.team.getCurrentTeamInfo().getAvatars());
        assertEquals(B, host.team.getCurrentAvatarEntity().getEntityTypeId());
        assertTrue(scene.getEntities().isEmpty());
    }
}
