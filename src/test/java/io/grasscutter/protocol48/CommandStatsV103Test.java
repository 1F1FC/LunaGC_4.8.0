package io.grasscutter.protocol48;

import static emu.grasscutter.game.props.FightProperty.*;
import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.command.commands.SetStatsCommand;
import emu.grasscutter.data.excels.avatar.AvatarData;
import emu.grasscutter.game.Account;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.FightProperty;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.AvatarFightPropNotifyOuterClass.AvatarFightPropNotify;
import emu.grasscutter.net.proto.EntityFightPropUpdateNotifyOuterClass.EntityFightPropUpdateNotify;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CommandStatsV103Test {
    static class TestPlayer extends Player {
        List<BasePacket> packets;

        @Override
        public boolean hasSentLoginPackets() {
            return true;
        }

        @Override
        public void sendPacket(BasePacket packet) {
            packets.add(packet);
        }

        @Override
        public void dropMessage(Object message) {}
    }

    static class TestWorld extends World {
        TestWorld() {
            super(null);
        }

        TestPlayer host;

        @Override
        public void broadcastPacket(BasePacket packet) {
            host.sendPacket(packet);
        }
    }

    static class TestScene extends Scene {
        TestScene() {
            super(null, null);
        }

        @Override
        public void broadcastPacket(BasePacket packet) {
            getWorld().broadcastPacket(packet);
        }
    }

    private final SetStatsCommand command = new SetStatsCommand();
    private TestPlayer player;
    private TestScene scene;
    private Avatar avatar;

    @BeforeAll
    static void init() {
        assertNotNull(Grasscutter.getConfig());
    }

    @BeforeEach
    void setup() throws Exception {
        player = allocate(TestPlayer.class);
        player.setAccount(new Account());
        player.packets = new ArrayList<>();
        set(player, Player.class, "teamManager", new TeamManager(player));
        var world = allocate(TestWorld.class);
        world.host = player;
        scene = allocate(TestScene.class);
        set(scene, Scene.class, "world", world);
        avatar = addAvatar(1);
        player.packets.clear();
    }

    private Avatar addAvatar(int id) throws Exception {
        var model = new Avatar();
        var data =
                new Gson()
                        .fromJson(
                                "{\"hpBase\":1000,\"attackBase\":100,\"defenseBase\":50,\"critical\":0.05}",
                                AvatarData.class);
        set(model, Avatar.class, "avatarData", data);
        set(model, Avatar.class, "proudSkillList", new HashSet<Integer>());
        set(model, Avatar.class, "guid", (long) id);
        set(model, Avatar.class, "owner", player);
        var entity = allocate(EntityAvatar.class);
        set(entity, EntityAvatar.class, "avatar", model);
        set(entity, GameEntity.class, "scene", scene);
        set(entity, GameEntity.class, "id", 0x01000000 + id);
        player.getTeamManager().getActiveTeam().add(entity);
        model.recalcStats();
        return model;
    }

    private void run(String... args) {
        command.execute(player, player, new ArrayList<>(List.of(args)));
    }

    private void assertSynced(FightProperty prop, float value) throws Exception {
        var full =
                player.packets.stream()
                        .filter(PacketAvatarFightPropNotify.class::isInstance)
                        .reduce((a, b) -> b)
                        .orElseThrow();
        var update =
                player.packets.stream()
                        .filter(PacketEntityFightPropUpdateNotify.class::isInstance)
                        .reduce((a, b) -> b)
                        .orElseThrow();
        var owner = AvatarFightPropNotify.parseFrom(full.getData());
        var entity = EntityFightPropUpdateNotify.parseFrom(update.getData());
        assertEquals(avatar.getGuid(), owner.getAvatarGuid());
        assertEquals(avatar.getEntityId(), entity.getEntityId());
        assertEquals(value, owner.getFightPropMapOrDefault(prop.getId(), 0));
        assertEquals(value, entity.getFightPropMapOrThrow(prop.getId()));
        assertNotNull(Protocol48.outbound(full));
        assertNotNull(Protocol48.outbound(update));
    }

    @Test
    void ordinarySetSurvivesRefreshAndStaysOnTheChosenAvatar() throws Exception {
        run("atk", "4321");
        run("set", "crate", "87%");
        var other = addAvatar(2);
        player.getTeamManager().setCurrentCharacterIndex(1);
        run("atk", "222");
        avatar.recalcStats(true);
        other.recalcStats();
        assertEquals(4321, avatar.getFightProperty(FIGHT_PROP_CUR_ATTACK));
        assertEquals(0.87f, avatar.getFightProperty(FIGHT_PROP_CRITICAL));
        assertEquals(222, other.getFightProperty(FIGHT_PROP_CUR_ATTACK));
        assertEquals(0.05f, other.getFightProperty(FIGHT_PROP_CRITICAL));
        player.getTeamManager().setCurrentCharacterIndex(0);
        run("atk", "555");
        avatar.recalcStats();
        assertEquals(555, avatar.getFightProperty(FIGHT_PROP_CUR_ATTACK));
        run("unlock", "atk");
        assertEquals(100, avatar.getFightProperty(FIGHT_PROP_CUR_ATTACK));
        assertEquals(0.87f, avatar.getFightProperty(FIGHT_PROP_CRITICAL));
        assertSynced(FIGHT_PROP_CUR_ATTACK, 100);
    }

    @Test
    void compoundInputsAreAppliedBeforeTotalsAndExplicitTotalsWin() throws Exception {
        run("atkb", "200");
        run("atk%", "50%");
        assertEquals(300, avatar.getFightProperty(FIGHT_PROP_CUR_ATTACK));
        assertSynced(FIGHT_PROP_CUR_ATTACK, 300);
        run("lock", "atk");
        run("atk%", "100%");
        avatar.recalcStats();
        assertEquals(300, avatar.getFightProperty(FIGHT_PROP_CUR_ATTACK));
        run("unfreeze", "atk");
        assertEquals(400, avatar.getFightProperty(FIGHT_PROP_CUR_ATTACK));
        run("unlock", "atk%");
        run("unlock", "atkb");
        assertSynced(FIGHT_PROP_CUR_ATTACK, 100);
    }

    @Test
    void hpFollowsMaxHpAndOrdinaryLiveResourcesRemainConsumable() throws Exception {
        run("hp", "500");
        run("maxhp", "2000");
        assertEquals(1000, avatar.getFightProperty(FIGHT_PROP_CUR_HP));
        assertSynced(FIGHT_PROP_CUR_HP, 1000);
        run("debt", "125");
        assertEquals(125, avatar.getFightProperty(FIGHT_PROP_CUR_HP_DEBTS));
        avatar.setFightProperty(FIGHT_PROP_CUR_HP, 600);
        avatar.setFightProperty(FIGHT_PROP_CUR_HP_DEBTS, 75);
        avatar.recalcStats();
        assertEquals(600, avatar.getFightProperty(FIGHT_PROP_CUR_HP), 0.001f);
        assertEquals(75, avatar.getFightProperty(FIGHT_PROP_CUR_HP_DEBTS));
        run("freeze", "hp", "900");
        run("lock", "debt", "100");
        avatar.recalcStats();
        assertEquals(900, avatar.getFightProperty(FIGHT_PROP_CUR_HP));
        assertEquals(100, avatar.getFightProperty(FIGHT_PROP_CUR_HP_DEBTS));
        run("unlock", "hp");
        run("unlock", "debt");
        run("unlock", "maxhp");
        assertEquals(450, avatar.getFightProperty(FIGHT_PROP_CUR_HP), 0.001f);
    }

    @Test
    void sceneAndPanelReceiveChangesAndUnlockIncludingZero() throws Exception {
        run("em", "320");
        assertSynced(FIGHT_PROP_ELEMENT_MASTERY, 320);
        player.packets.clear();
        run("unlock", "em");
        assertSynced(FIGHT_PROP_ELEMENT_MASTERY, 0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"NaN", "Infinity", "1e80", "-Infinity%"})
    void invalidValuesNeverReplaceGoodStats(String input) {
        run("atk", input);
        assertEquals(100, avatar.getFightProperty(FIGHT_PROP_CUR_ATTACK));
        assertTrue(avatar.getFightPropOverrides().isEmpty());
        assertTrue(player.packets.isEmpty());
    }

    @Test
    void missingActiveAvatarIsHandled() {
        player.getTeamManager().getActiveTeam().clear();
        assertDoesNotThrow(() -> run("atk", "333"));
    }
}
