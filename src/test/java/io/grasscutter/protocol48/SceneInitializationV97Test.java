package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.Message;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.world.World;
import emu.grasscutter.net.proto.AbilitySyncStateInfoOuterClass.AbilitySyncStateInfo;
import emu.grasscutter.net.proto.SceneDataNotifyOuterClass.SceneDataNotify;
import emu.grasscutter.net.proto.SceneTeamAvatarOuterClass.SceneTeamAvatar;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.PacketSceneDataNotify;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SceneInitializationV97Test {
    private static final String FIXTURE = "element-view-v97-4.8.pb";

    @Test
    void sceneDataPreservesTheHostsTagsForTheEnteringScene() throws Exception {
        var host = allocate(Player.class);
        var guest = allocate(Player.class);
        var world = allocate(World.class);
        var tags = Set.of(148, 136, 137, 138);
        set(host, Player.class, "sceneTags", Map.of(3, tags));
        set(guest, Player.class, "sceneTags", Map.of(3, Set.of(101)));
        set(guest, Player.class, "sceneId", 3);
        set(world, World.class, "host", host);
        guest.setWorld(world);
        var packet = Protocol48.outbound(new PacketSceneDataNotify(guest));
        assertNotNull(packet);
        assertEquals(8946, packet.getOpcode());
        var actual = parse(FIXTURE, "JNFHIEINGOG", packet.getData());
        assertEquals(tags, Set.copyOf((List<?>) field(actual, 7)));
        assertEquals(Set.of(101), guest.getSceneTags().get(3));
        assertEquals(tags, host.getSceneTags().get(3));
    }

    @Test
    void emptySceneDataStillHasAnOpcodeAndCanClearStaleTags() throws Exception {
        var player = allocate(Player.class);
        set(player, Player.class, "sceneTags", Map.of());
        set(player, Player.class, "sceneId", 3);
        var packet = Protocol48.outbound(new PacketSceneDataNotify(player));
        assertNotNull(packet);
        assertEquals(8946, packet.getOpcode());
        assertTrue(((List<?>) field(parse(FIXTURE, "JNFHIEINGOG", packet.getData()), 7)).isEmpty());
    }

    @Test
    void sceneDataUsesTheNativeOpcodeAndArchivedTagVector() throws Exception {
        assertEquals(8946, Protocol48.opcode("SceneDataNotify"));
        var old =
                SceneDataNotify.newBuilder().addAllSceneTagIdList(List.of(148, 136, 137, 138)).build();
        var actual =
                parse(FIXTURE, "JNFHIEINGOG", Protocol48.outbound("SceneDataNotify", old.toByteArray()));
        var archived = parse(FIXTURE, "JNFHIEINGOG", HexFormat.of().parseHex("3a089401880189018a01"));
        assertEquals(archived, actual);
        assertTrue(actual.getUnknownFields().asMap().isEmpty());
        assertEquals(
                old,
                SceneDataNotify.parseFrom(Protocol48.inbound("SceneDataNotify", actual.toByteArray())));
    }

    @Test
    void teamSnapshotKeepsBothPresentEmptyAbilityStates() throws Exception {
        var old =
                SceneTeamAvatar.newBuilder()
                        .setEntityId(0x01000003)
                        .setAvatarAbilityInfo(AbilitySyncStateInfo.getDefaultInstance())
                        .setWeaponAbilityInfo(AbilitySyncStateInfo.getDefaultInstance())
                        .build();
        var actual =
                parse(FIXTURE, "AEHHBCPKHKD", Protocol48.outbound("SceneTeamAvatar", old.toByteArray()));
        assertTrue(actual.hasField(actual.getDescriptorForType().findFieldByNumber(13)));
        assertTrue(actual.hasField(actual.getDescriptorForType().findFieldByNumber(10)));
        var restored =
                SceneTeamAvatar.parseFrom(Protocol48.inbound("SceneTeamAvatar", actual.toByteArray()));
        assertTrue(restored.hasAvatarAbilityInfo());
        assertTrue(restored.hasWeaponAbilityInfo());
    }

    @Test
    void teamSnapshotDoesNotSwapAvatarAndWeaponAbilityStates() throws Exception {
        var old =
                SceneTeamAvatar.newBuilder()
                        .setAvatarAbilityInfo(AbilitySyncStateInfo.newBuilder().setIsInited(true))
                        .setWeaponAbilityInfo(AbilitySyncStateInfo.getDefaultInstance())
                        .build();
        var actual =
                parse(FIXTURE, "AEHHBCPKHKD", Protocol48.outbound("SceneTeamAvatar", old.toByteArray()));
        assertEquals(true, field((Message) field(actual, 13), 1));
        assertEquals(false, field((Message) field(actual, 10), 1));
        assertEquals(
                old,
                SceneTeamAvatar.parseFrom(Protocol48.inbound("SceneTeamAvatar", actual.toByteArray())));
    }
}
