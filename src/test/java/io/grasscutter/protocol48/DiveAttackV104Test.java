package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import com.google.protobuf.*;
import emu.grasscutter.data.binout.AbilityData;
import emu.grasscutter.data.binout.AbilityModifier.AbilityModifierAction;
import emu.grasscutter.data.excels.avatar.AvatarData;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.props.ElementType;
import emu.grasscutter.game.world.Scene;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.EvtDoSkillSuccNotifyOuterClass.EvtDoSkillSuccNotify;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.recv.HandlerAbilityInvocationsNotify;
import emu.grasscutter.utils.JsonUtils;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DiveAttackV104Test {
    private static final String SCHEMA = "dive-attack-v104-4.8.pb";
    private static final int MONSTER = 0x02000005;
    private ArlecchinoNormalV70Test f;
    private Enemy enemy;

    static class Enemy extends EntityMonster {
        float damageTaken;

        Enemy() {
            super(null, null, null, null, 1);
        }

        @Override
        public void damage(float amount, int killerId, ElementType element) {
            damageTaken += amount;
            if (damageTaken >= 500) getScene().killEntity(this, killerId);
        }
    }

    @BeforeEach
    void setup() throws Exception {
        f = new ArlecchinoNormalV70Test();
        f.setup();
        f.handler.registerPacketHandler(HandlerAbilityInvocationsNotify.class);
        set(f.player.scene, Scene.class, "players", List.of(f.player));
        set(f.avatar.getAvatar(), Avatar.class, "avatarData", new AvatarData());
        set(f.avatar.getAvatar(), Avatar.class, "extraAbilityEmbryos", new HashSet<String>());
        enemy = allocate(Enemy.class);
        f.fixture.entity(enemy, MONSTER);
        f.player.team.updateDiveState(f.avatar, 59);
        f.player.scene.world.packets.clear();
    }

    void cast(int skill) throws Exception {
        var body =
                UnknownFieldSet.newBuilder()
                        .mergeVarintField(11, f.avatar.getId())
                        .mergeVarintField(14, skill)
                        .build();
        var event =
                EvtDoSkillSuccNotify.parseFrom(
                        Protocol48.inbound("EvtDoSkillSuccNotify", body.toByteArray()));
        f.player.manager.onSkillStart(f.player, event.getSkillId(), event.getCasterId());
    }

    // Captured server-only 4.8 releases, with the fixture avatar's ID substituted.
    DynamicMessage shot(boolean held, int modifier) throws Exception {
        var start =
                HexFormat.of()
                        .parseHex(
                                held
                                        ? "088180800820075900e8508fbd4f92407a0a0819183658cb8106701d"
                                        : "088180800820075900009ca7ea6b41407a0a081c181458e38106701d");
        var end =
                HexFormat.of()
                        .parseHex(
                                "08818080081a0220%02x200270017a0608%02x1815701d".formatted(modifier, modifier));
        var body =
                UnknownFieldSet.newBuilder()
                        .mergeLengthDelimitedField(1, ByteString.copyFrom(start))
                        .mergeLengthDelimitedField(1, ByteString.copyFrom(end))
                        .build();
        return f.raw("FOLMMKLFEGK", 12, 1379, 7, body.toByteString());
    }

    DynamicMessage hit(int attacker, int ability, float damage) throws Exception {
        var attack =
                f.raw(
                        "PJFLGCFCBDD",
                        11,
                        attacker,
                        15,
                        MONSTER,
                        6,
                        damage,
                        14,
                        f.raw("FFLGGAMNGDN", 15, ability));
        var body = f.raw("EKOOAPLOMHG", 9, attack);
        var entry = f.raw("MAMHOMEDGIP", 9, body.toByteString(), 12, 1, 14, 1);
        return f.raw(
                "FOLMMKLFEGK", 12, 25474, 7, f.raw("KHOEFIPFACB", 1, List.of(entry)).toByteString());
    }

    void union(DynamicMessage... commands) throws Exception {
        f.handler.handle(
                f.session, 21127, new byte[0], f.raw("CJDAPNDCKNM", 7, List.of(commands)).toByteArray());
        assertTrue(f.player.attacks.isEmpty());
    }

    List<BasePacket> syncs() {
        return f.player.scene.world.packets.stream().filter(p -> p.getOpcode() == 6587).toList();
    }

    Message only(Message parent, int tag) {
        var values = (List<?>) field(parent, tag);
        assertEquals(1, values.size());
        return (Message) values.get(0);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void singleSharedDeadlineOnHitInEitherUnionOrder(boolean held) throws Exception {
        cast(20046);
        var release = shot(held, held ? 24 : 23);
        var attack = hit(f.avatar.getId(), 29, 120);
        long before = System.currentTimeMillis();
        if (held) union(attack, release);
        else union(release, attack);
        long after = System.currentTimeMillis();
        assertEquals(120, enemy.damageTaken);
        assertEquals(1, syncs().size());
        var packet = Protocol48.outbound(syncs().get(0));
        assertEquals(6587, packet.getOpcode());
        var nativePacket = parse(SCHEMA, "GLKJOAIKOGP", packet.getData());
        assertEquals(false, field(nativePacket, 7));
        var group = only(nativePacket, 2);
        assertEquals(20046, field(group, 1));
        var timer = only((Message) field(group, 2), 13);
        assertEquals(0, field(timer, 4));
        long deadline = (long) field(timer, 10);
        assertTrue(deadline >= before + 1500 && deadline <= after + 1500);
        union(attack);
        assertEquals(240, enemy.damageTaken);
        assertEquals(1, syncs().size());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void missesCannotArmAnotherHit(boolean held) throws Exception {
        cast(20046);
        union(shot(held, held ? 27 : 26));
        assertTrue(syncs().isEmpty());
        union(hit(f.avatar.getId(), 29, 10));
        assertTrue(syncs().isEmpty());
    }

    @Test
    void lethalHitWithoutIdentifierUsesTheConfirmedTargetBranch() throws Exception {
        cast(20046);
        union(shot(false, 23));
        union(hit(f.avatar.getId(), 0, 600));
        assertNull(f.player.scene.getEntityById(MONSTER));
        assertEquals(1, syncs().size());
    }

    @Test
    void unrelatedAttacksDoNotConsumeTheShot() throws Exception {
        cast(20046);
        union(shot(false, 23), hit(f.avatar.getId(), 5, 10), hit(f.fixture.gadget.getId(), 29, 10));
        assertTrue(syncs().isEmpty());
        union(hit(f.avatar.getId(), 29, 10));
        assertEquals(1, syncs().size());
    }

    @Test
    void leavingTheWaterAndSceneInitializationDiscardOutstandingHits() throws Exception {
        cast(20046);
        union(shot(false, 23));
        f.player.team.updateDiveState(f.avatar, 14);
        f.player.team.updateDiveState(f.avatar, 58);
        union(hit(f.avatar.getId(), 29, 10));
        assertTrue(syncs().isEmpty());
        cast(20046);
        union(shot(true, 24));
        f.player.team.resetDiveState();
        f.player.team.updateDiveState(f.avatar, 58);
        union(hit(f.avatar.getId(), 29, 10));
        assertTrue(syncs().isEmpty());
    }

    @Test
    void landAndOtherUnderwaterSkillsDoNotResync() throws Exception {
        cast(20059);
        union(shot(false, 23), hit(f.avatar.getId(), 29, 10));
        f.player.team.updateDiveState(f.avatar, 2);
        cast(20046);
        union(shot(false, 23), hit(f.avatar.getId(), 29, 10));
        assertTrue(syncs().isEmpty());
    }

    @Test
    void releaseAndTargetIndicesMatchTheInstalledResources() throws Exception {
        var json =
                JsonParser.parseString(
                                Files.readString(
                                        Path.of(
                                                "resources/BinOutput/Ability/Temp/ConfigAbility_Activity_Absorb_Shoot.json")))
                        .getAsJsonArray();
        var data = JsonUtils.decode(json.get(1).getAsJsonObject().get("Default"), AbilityData.class);
        assertEquals("ActivityAbility_Absorb_Shoot", data.abilityName);
        data.initialize();
        for (int id : List.of(98531, 98507)) {
            var action = data.localIdToAction.get(id);
            assertEquals(AbilityModifierAction.Type.AvatarShareCDSkillStart, action.type);
            assertEquals(20046, action.skillID);
        }
        assertEquals(
                List.of(
                        "Shoot_HasTarget",
                        "Shoot_HasTarget_Long",
                        "Shoot_Long",
                        "Shoot_NoTarget",
                        "Shoot_NoTarget_Long",
                        "Shoot_Short"),
                data.modifiers.keySet().stream().sorted().toList().subList(23, 29));
        var skills =
                JsonParser.parseString(
                                Files.readString(
                                        Path.of("resources/ExcelBinOutput/AvatarSkillExcelConfigData.json")))
                        .getAsJsonArray();
        var skill =
                java.util.stream.StreamSupport.stream(skills.spliterator(), false)
                        .map(e -> e.getAsJsonObject())
                        .filter(e -> e.get("id").getAsInt() == 20046)
                        .findFirst()
                        .orElseThrow();
        assertEquals(20046, skill.get("shareCDID").getAsInt());
        assertEquals(1.5, skill.get("cdTime").getAsDouble());
    }
}
