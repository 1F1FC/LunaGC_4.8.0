package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.FairyTalesCombatProtocolTest.*;
import static io.grasscutter.protocol48.FairyTalesSceneV141Test.load;
import static io.grasscutter.protocol48.NativeProtocolFixture.field;
import static io.grasscutter.protocol48.RoleCombatEntryProtocolTest.vector;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.data.excels.avatar.*;
import emu.grasscutter.data.excels.dungeon.*;
import emu.grasscutter.data.excels.monster.MonsterCurveData;
import emu.grasscutter.data.excels.scene.SceneData;
import emu.grasscutter.data.excels.trial.*;
import emu.grasscutter.data.excels.weapon.WeaponCurveData;
import emu.grasscutter.game.activity.*;
import emu.grasscutter.game.activity.condition.ActivityConditionExecutor;
import emu.grasscutter.game.entity.EntityMonster;
import emu.grasscutter.game.props.*;
import emu.grasscutter.game.world.Scene;
import emu.grasscutter.net.packet.PacketHandler;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.GameServerPacketHandler;
import emu.grasscutter.server.packet.send.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;

/** Archived 4.8 messages, production routing, actual scene handshake, combat and exit. */
class RechargeDiskV150Test {
    private static final int[][] TRIALS = {
        {6084, 6056, 6048}, {6081, 6037, 6010}, {6080, 6042, 6077},
        {6039, 6006, 6018}, {6071, 6062, 6051}, {6079, 6038, 6019}
    };
    private static Descriptors.FileDescriptor schema;
    private static GameServerPacketHandler router;
    private final FairyTalesTrialV142Test combat = new FairyTalesTrialV142Test();
    private final FairyTalesSceneV141Test fixture = combat.fixture;
    private FairyTalesSceneV141Test.Host host;
    private Activities activities;

    static class Activities extends FairyTalesTrialV142Test.Activities {
        ActivityConfigItem config;
        @Override public Collection<ActivityConfigItem> getActivityConfigs() { return List.of(config); }
        @Override public boolean isActivityOpen(int id) { return id == 5202 && available; }
    }

    @BeforeAll static void resources() throws Exception {
        FairyTalesTrialV142Test.data();
        router = new GameServerPacketHandler(PacketHandler.class);
        try (var in = RechargeDiskV150Test.class.getResourceAsStream("/protocol48/all-native-v78.pb")) {
            schema = Descriptors.FileDescriptor.buildFrom(
                    DescriptorProtos.FileDescriptorSet.parseFrom(in).getFile(0), new Descriptors.FileDescriptor[0]);
        }
        load("Scene", SceneData.class, GameData.getSceneDataMap(), id -> id == 3 || id >= 47741 && id <= 47746);
        load("DungeonPass", DungeonPassConfigData.class, GameData.getDungeonPassConfigDataMap(), id -> id == 159);
        load("Dungeon", DungeonData.class, GameData.getDungeonDataMap(), id -> id >= 9121 && id <= 9126);
        for (int id = 9121; id <= 9126; id++) {
            var dungeon = JSON.fromJson(JSON.toJson(GameData.getDungeonDataMap().get(id)),
                    RoleCombatEntryProtocolTest.TestDungeon.class);
            int scene = dungeon.getSceneId();
            var lua = Files.readString(Path.of("resources/Scripts/Scene/" + scene + "/scene" + scene + ".lua"));
            dungeon.pos = vector(lua, "born_pos");
            dungeon.rot = vector(lua, "born_rot");
            GameData.getDungeonDataMap().put(id, dungeon);
        }
        load("MonsterCurve", MonsterCurveData.class, GameData.getMonsterCurveDataMap(), Set.of(40,70,90)::contains);
        load("TrialAvatar", TrialAvatarData.class, GameData.getTrialAvatarDataMap(), id -> id >= 6000 && id <= 6084);
        load("TrialAvatarTemplate", TrialAvatarTemplateData.class, GameData.getTrialAvatarTemplateDataMap(), id -> true);
        load("TrialReliquary", TrialReliquaryData.class, GameData.getTrialReliquaryDataMap(), id -> true);
        var ids = new HashSet<Integer>();
        for (var level : TRIALS) for (var trial : level) ids.add(avatarId(trial));
        load("AvatarSkillDepot", AvatarSkillDepotData.class, GameData.getAvatarSkillDepotDataMap(),
                id -> ids.contains(10000000 + id / 100) && !GameData.getAvatarSkillDepotDataMap().containsKey(id));
        load("Avatar", AvatarData.class, GameData.getAvatarDataMap(),
                id -> ids.contains(id) && !GameData.getAvatarDataMap().containsKey(id));
        load("WeaponCurve", WeaponCurveData.class, GameData.getWeaponCurveDataMap(), id -> id == 80);
        load("Weapon", ItemData.class, GameData.getItemDataMap(), Set.of(11401,12401,13401,14401,15401)::contains);
        load("Reliquary", ItemData.class, GameData.getItemDataMap(), Set.of(81514,81524,81534,81544,81554)::contains);
    }

    @AfterAll static void reset() { FairyTalesTrialV142Test.reset(); }

    @BeforeEach void setup() throws Exception {
        combat.setup();
        host = fixture.host;
        activities = allocate(Activities.class);
        activities.config = new ActivityConfigItem();
        activities.config.setActivityId(5202);
        activities.config.setActivityType(4803);
        activities.config.setScheduleId(5202001);
        activities.config.setBeginTime(new Date(System.currentTimeMillis() - 7L * 86400000));
        activities.config.setEndTime(new Date(System.currentTimeMillis() + 86400000));
        activities.available = true;
        host.activity = activities;
        var source = fixture.realm.rooms.remove(100);
        set(source, Scene.class, "sceneData", GameData.getSceneDataMap().get(3));
        fixture.realm.rooms.put(3, source);
        host.setSceneId(3);
    }

    @AfterEach void restore() { combat.restore(); }

    private static int avatarId(int trial) {
        return GameData.getTrialAvatarDataMap().get(trial).getTrialAvatarParamList().get(0);
    }

    private static DynamicMessage decode(String name, byte[] bytes) throws Exception {
        var parsed = DynamicMessage.parseFrom(schema.findMessageTypeByName(name), bytes);
        assertTrue(parsed.getUnknownFields().asMap().isEmpty(), name);
        return parsed;
    }

    private Message response(int opcode, String name) throws Exception {
        var matches = host.packets.stream().filter(p -> p.getOpcode() == opcode).toList();
        assertEquals(1, matches.size(), name);
        return decode(name, Protocol48.outbound(matches.get(0)).getData());
    }

    private void send(int opcode, String name, UnknownFieldSet request) throws Exception {
        host.packets.clear();
        router.handle(host.getSession(), opcode, new byte[0], decode(name, request.toByteArray()).toByteArray());
    }

    @ParameterizedTest @CsvSource({"0,2", "1,2", "2,2", "5,5", "8,8", "9,8"})
    void trainingUsesPlayerTier(int world, int tier) throws Exception {
        var player = new emu.grasscutter.game.player.Player() {
            @Override public int getWorldLevel() { return world; }
        };
        var handler = new DefaultActivityHandler();
        handler.setActivityConfigItem(activities.config);
        var data = PlayerActivityData.of().player(player).watcherInfoMap(Map.of()).build();
        var info = handler.toProto(data, new ActivityConditionExecutor() {
            public List<Integer> getMeetActivitiesConditions(List<Integer> ids) { return List.of(); }
            public boolean meetsCondition(int id) { return false; }
        });
        var query = emu.grasscutter.net.proto.GetActivityInfoRspOuterClass.GetActivityInfoRsp
                .newBuilder().addActivityInfoList(info).build();
        var result = decode("PDNIDNPLGAO", Protocol48.outbound("GetActivityInfoRsp", query.toByteArray()));
        var entry = (Message) ((List<?>) field(result, 1)).get(0);
        var notify = decode("LDJDKKKOOAB", Protocol48.outbound(new PacketActivityInfoNotify(info)).getData());
        assertEquals(entry, field(notify, 11));
        assertEquals(tier, field(entry, 1112));
        assertEquals(6, ((List<?>) field((Message) field(entry, 2025), 6)).size());
    }

    private Message preview(int key) throws Exception {
        send(25359, "MIJIEGNPAHO", UnknownFieldSet.newBuilder().mergeVarintField(8, key).build());
        var result = response(20725, "ONINPNANJCC");
        assertEquals(key, field(result, 6));
        return result;
    }

    private static UnknownFieldSet build(int level, int difficulty, int... leaders) {
        return lineups(level, difficulty, Arrays.stream(leaders).mapToObj(id -> new int[]{id}).toArray(int[][]::new));
    }

    private static UnknownFieldSet lineups(int level, int difficulty, int[]... groups) {
        var build = UnknownFieldSet.newBuilder().mergeVarintField(5, difficulty).mergeVarintField(14, 12);
        for (var group : groups) {
            var team = UnknownFieldSet.newBuilder().mergeVarintField(6, 1).mergeVarintField(7, 2);
            for (int id : group) {
                var member = UnknownFieldSet.newBuilder().mergeVarintField(5, Math.abs(id));
                if (id < 0) member.mergeVarintField(14, 1);
                team.mergeLengthDelimitedField(2, member.build().toByteString());
            }
            build.mergeLengthDelimitedField(6, team.build().toByteString());
        }
        return UnknownFieldSet.newBuilder().mergeVarintField(12, level)
                .mergeLengthDelimitedField(9, build.build().toByteString()).build();
    }

    private int enter(UnknownFieldSet request) throws Exception {
        send(22252, "OKPKFHJHPHF", request);
        return (int) field(response(3495, "CFFNPKJKCOH"), 15);
    }

    private void destination(int level) throws Exception {
        var room = fixture.realm.rooms.remove(47817);
        set(room, Scene.class, "sceneData", GameData.getSceneDataMap().get(47740 + level));
        fixture.realm.rooms.put(47740 + level, room);
    }

    @ParameterizedTest @ValueSource(ints = {1,2,3,4,5,6})
    void previewAndPlayThreeRounds(int level) throws Exception {
        destination(level);
        var owned = Map.copyOf(host.storage.values);
        var result = preview(52020 + level);
        assertEquals(0, field(result, 10));
        var previews = (List<?>) field(result, 11);
        assertEquals(3, previews.size());
        for (int i = 0; i < 3; i++) {
            var avatar = (Message) previews.get(i);
            int trial = TRIALS[level - 1][i];
            assertEquals(avatarId(trial), field(avatar, 1));
            assertEquals(6, ((List<?>) field(avatar, 5)).size());
            assertFalse(((List<?>) field(avatar, 7)).isEmpty());
            assertEquals(trial, field((Message) field(avatar, 9), 1));
        }
        assertEquals(owned, host.storage.values);
        int trial = avatarId(TRIALS[level - 1][0]);
        int difficulty = 1 + (level - 1) % 3;
        var request = build(level, difficulty, -trial, C, A);
        assertEquals(0, enter(request));
        var scene = host.getScene();
        assertEquals(47740 + level, scene.getId());
        assertEquals(1344, scene.getPrevScenePoint());
        assertEquals(3, scene.getPrevScene());
        assertEquals(9120 + level, scene.getDungeonManager().getDungeonData().getId());
        assertEquals(level, field(response(5128, "JLBCDGDAOHI"), 4));
        var mirror = (Message) ((List<?>) field(response(920, "NIPEOHLOLEE"), 6)).get(0);
        assertEquals(host.team.getCurrentCharacterGuid(), field(mirror, 2));
        assertNotEquals(field((Message) previews.get(0), 2), field(mirror, 2));
        assertEquals(0, enter(request));
        assertEquals(1, host.packets.size());
        combat.loadScene();
        combat.start();
        assertEquals(101, scene.getChallenge().getChallengeIndex());
        for (int expected : List.of(trial, C, A)) {
            assertEquals(expected, host.team.getCurrentAvatarEntity().getEntityTypeId());
            var monsters = scene.getEntities().values().stream().filter(EntityMonster.class::isInstance)
                    .map(EntityMonster.class::cast).toList();
            assertFalse(monsters.isEmpty());
            for (var monster : monsters) {
                assertEquals(List.of(40,70,90).get(difficulty - 1), monster.getLevel());
                monster.damage(monster.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP),
                        host.team.getCurrentAvatarEntity().getId(), ElementType.None);
            }
        }
        assertTrue(scene.getDungeonManager().isFinishedSuccessfully());
        fixture.only(PacketDungeonSettleNotify.class);
        host.getSession().getServer().getDungeonSystem().exitDungeon(host);
        assertEquals(3, host.getSceneId());
        assertEquals(owned, host.storage.values);
        assertEquals(List.of(A,B), host.team.getCurrentTeamInfo().getAvatars());
        assertEquals(B, host.team.getCurrentAvatarEntity().getEntityTypeId());
        fixture.only(PacketAvatarDelNotify.class);
    }

    @Test void fullTeamCanSwitchToTrialAndExitWithoutLeakingResonance() throws Exception {
        destination(6);
        var owned = host.storage.getAvatarById(B);
        assertEquals(0, enter(lineups(6, 2, new int[]{A, -B, C, 10000014}, new int[]{B}, new int[]{-B})));
        var trial = host.team.getActiveTeam().get(1).getAvatar();
        assertEquals(6038, trial.getTrialAvatarId());
        assertNotSame(owned, trial);
        assertFalse(host.team.getTeamResonances().isEmpty());
        combat.loadScene();
        combat.start();
        host.team.changeAvatar(trial.getGuid());
        assertSame(trial, host.team.getCurrentAvatarEntity().getAvatar());
        host.getSession().getServer().getDungeonSystem().exitDungeon(host);
        assertSame(owned, host.team.getCurrentAvatarEntity().getAvatar());
        assertTrue(host.team.getTeamResonances().isEmpty());
        assertTrue(host.team.getTeamResonancesConfig().isEmpty());
        fixture.only(PacketAvatarDelNotify.class);
    }

    @Test void retryRestoresFirstTeamAfterSwitchingToOwnedCopy() throws Exception {
        destination(6);
        var dungeons = host.getSession().getServer().getDungeonSystem();
        assertEquals(0, enter(build(6, 2, -B, B, A)));
        var trial = host.team.getCurrentAvatarEntity().getAvatar();
        var scene = host.getScene();
        combat.loadScene();
        combat.start();
        for (var entity : List.copyOf(scene.getEntities().values())) {
            if (entity instanceof EntityMonster monster) {
                monster.damage(monster.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP),
                        host.team.getCurrentAvatarEntity().getId(), ElementType.None);
            }
        }
        var owned = host.storage.getAvatarById(B);
        assertSame(owned, host.team.getCurrentAvatarEntity().getAvatar());
        fixture.realm.reject = true;
        dungeons.restartDungeon(host);
        assertSame(owned, host.team.getCurrentAvatarEntity().getAvatar());
        assertTrue(scene.getChallenge().inProgress());
        fixture.realm.reject = false;
        host.packets.clear();
        dungeons.restartDungeon(host);
        assertNull(scene.getChallenge());
        assertSame(trial, host.team.getCurrentAvatarEntity().getAvatar());
        assertEquals(1, field(response(5128, "JLBCDGDAOHI"), 14));
        assertTrue(host.packets.stream().noneMatch(PacketAvatarDelNotify.class::isInstance));
        combat.loadScene();
        combat.start();
        assertEquals(0, scene.getChallenge().getScore().get());
        dungeons.exitDungeon(host);
        assertSame(owned, host.team.getCurrentAvatarEntity().getAvatar());
    }

    @Test void unavailableInvalidAndRejectedEntriesLeaveTeamsUntouched() throws Exception {
        destination(1);
        activities.available = false;
        assertEquals(13471, field(preview(52021), 10));
        assertEquals(13471, enter(build(1,1,A,B,C)));
        activities.available = true;
        activities.config.setBeginTime(new Date(System.currentTimeMillis() - 60000));
        assertEquals(13471, field(preview(52022), 10));
        assertEquals(13471, enter(build(2,1,A,B,C)));
        assertEquals(13472, enter(build(1,1,A,B)));
        assertEquals(13472, enter(build(1,4,A,B,C)));
        assertEquals(13472, enter(lineups(1,1,new int[]{A,A},new int[]{B},new int[]{C})));
        assertEquals(13472, enter(lineups(1,1,new int[]{A,B,C,10000014,-10000099},new int[]{B},new int[]{C})));
        assertEquals(13472, enter(build(1,1,-10000002,B,C)));
        assertEquals(13472, enter(build(1,1,10000002,B,C)));
        fixture.realm.reject = true;
        assertEquals(13473, enter(build(1,1,-10000099,B,C)));
        assertEquals(1, host.packets.size());
        assertEquals(3, host.getSceneId());
        assertEquals(List.of(A,B), host.team.getCurrentTeamInfo().getAvatars());
        fixture.realm.reject = false;
        assertEquals(0, enter(build(1,1,A,A,A)));
    }
}
