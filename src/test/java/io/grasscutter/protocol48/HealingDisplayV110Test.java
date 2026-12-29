package io.grasscutter.protocol48;

import static emu.grasscutter.game.props.FightProperty.*;
import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.world.Scene;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.ChangeEnergyReasonOuterClass.ChangeEnergyReason;
import emu.grasscutter.net.proto.ChangeHpReasonOuterClass.ChangeHpReason;
import emu.grasscutter.net.proto.PropChangeReasonOuterClass.PropChangeReason;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.PacketEntityFightPropChangeReasonNotify;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class HealingDisplayV110Test {
    private static class RecordingScene extends Scene {
        List<BasePacket> packets;

        RecordingScene() {
            super(null, null);
        }

        @Override
        public void broadcastPacket(BasePacket packet) {
            packets.add(packet);
        }
    }

    private final List<BasePacket> packets = new ArrayList<>();
    private EntityAvatar avatar;

    @BeforeEach
    void setup() throws Exception {
        var scene = allocate(RecordingScene.class);
        scene.packets = packets;
        avatar = allocate(EntityAvatar.class);
        set(avatar, GameEntity.class, "scene", scene);
        set(avatar, GameEntity.class, "id", 0x01000001);
        set(avatar, EntityAvatar.class, "avatar", new Avatar());
        avatar.setFightProperty(FIGHT_PROP_MAX_HP, 10000f);
    }

    // Inspect the actual 4.8 wire tags without translating back through the same bridge.
    private UnknownFieldSet wire(BasePacket packet, int opcode) throws Exception {
        var nativePacket = Protocol48.outbound(packet);
        assertNotNull(nativePacket);
        assertEquals(opcode, nativePacket.getOpcode());
        return UnknownFieldSet.parseFrom(nativePacket.getData());
    }

    private void assertHpDelta(BasePacket packet, float amount, long reason, long hpReason)
            throws Exception {
        var event = wire(packet, 6342);
        assertEquals(List.of((long) avatar.getId()), event.getField(7).getVarintList());
        assertEquals(List.of(1010L), event.getField(5).getVarintList());
        assertEquals(List.of(hpReason), event.getField(2).getVarintList());
        assertEquals(reason == 0 ? List.of() : List.of(reason), event.getField(8).getVarintList());
        assertEquals(
                List.of(amount),
                event.getField(11).getFixed32List().stream().map(Float::intBitsToFloat).toList(),
                "4.8 HP delta");
    }

    @ParameterizedTest
    @CsvSource({"4000,1250,1250", "9800,1250,200", "500,37.25,37.25"})
    void healSendsNewHpAndActualGainSeparately(float before, float requested, float gain)
            throws Exception {
        avatar.setFightProperty(FIGHT_PROP_CUR_HP, before);
        assertEquals(gain, avatar.heal(requested));
        assertEquals(before + gain, avatar.getFightProperty(FIGHT_PROP_CUR_HP));
        assertEquals(2, packets.size());
        var update = wire(packets.get(0), 5236);
        var entry = UnknownFieldSet.parseFrom(update.getField(13).getLengthDelimitedList().get(0));
        assertEquals(List.of(1010L), entry.getField(1).getVarintList());
        assertEquals(List.of(Float.floatToIntBits(before + gain)), entry.getField(2).getFixed32List());
        assertHpDelta(packets.get(1), gain, 3, 101);
    }

    @Test
    void foodOnActiveAvatarUsesTheSameDelta() throws Exception {
        var player = allocate(Player.class);
        var team = allocate(TeamManager.class);
        set(team, TeamManager.class, "avatars", List.of(avatar));
        set(player, Player.class, "teamManager", team);
        set(avatar.getAvatar(), Avatar.class, "owner", player);
        avatar.setFightProperty(FIGHT_PROP_CUR_HP, 9700);
        assertEquals(300f, avatar.getAvatar().healFromFood(1200f));
        assertHpDelta(packets.get(1), 300f, 3, 101);
    }

    @Test
    void mutedHealingKeepsItsOriginalReason() throws Exception {
        avatar.setFightProperty(FIGHT_PROP_CUR_HP, 1000f);
        assertEquals(50f, avatar.heal(50f, true));
        assertHpDelta(packets.get(1), 50f, 0, 101);
    }

    @ParameterizedTest
    @ValueSource(floats = {0f, 10000f})
    void deadOrFullAvatarDoesNotEmitHealing(float hp) {
        avatar.setFightProperty(FIGHT_PROP_CUR_HP, hp);
        assertEquals(0f, avatar.heal(500f));
        assertEquals(hp, avatar.getFightProperty(FIGHT_PROP_CUR_HP));
        assertTrue(packets.isEmpty());
    }

    @Test
    void statuePacketPreservesItsDeltaAndParameters() throws Exception {
        var packet =
                new PacketEntityFightPropChangeReasonNotify(
                        avatar,
                        FIGHT_PROP_CUR_HP,
                        275.5f,
                        List.of(3),
                        PropChangeReason.PROP_CHANGE_REASON_STATUE_RECOVER,
                        ChangeHpReason.CHANGE_HP_REASON_ADD_STATUE);
        assertHpDelta(packet, 275.5f, 1, 105);
        assertEquals(
                List.of(com.google.protobuf.ByteString.copyFrom(new byte[] {3})),
                wire(packet, 6342).getField(9).getLengthDelimitedList());
    }

    @Test
    void energyCostStaysNegativeAndIsNotAHeal() throws Exception {
        var packet =
                new PacketEntityFightPropChangeReasonNotify(
                        avatar,
                        FIGHT_PROP_CUR_FIRE_ENERGY,
                        -60f,
                        ChangeEnergyReason.CHANGE_ENERGY_REASON_SKILL_START);
        var event = wire(packet, 6342);
        assertEquals(List.of(Float.floatToIntBits(-60f)), event.getField(11).getFixed32List());
        assertEquals(List.of(1L), event.getField(6).getVarintList());
        assertFalse(event.hasField(2));
    }
}
