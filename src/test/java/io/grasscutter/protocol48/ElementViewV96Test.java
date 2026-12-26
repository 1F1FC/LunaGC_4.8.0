package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import emu.grasscutter.data.excels.avatar.AvatarData;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.entity.EntityAvatar;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.PacketAbilityChangeNotify;
import emu.grasscutter.utils.Utils;
import java.util.HashSet;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ElementViewV96Test {
    @ParameterizedTest
    @ValueSource(ints = {58, 59, 60, 61, 64, 65, 66})
    void sceneAndCombatTransitions(int motion) throws Exception {
        var fixture = new ArlecchinoNormalV70Test();
        fixture.setup();
        var a = fixture.avatar;
        var team = fixture.player.team;
        set(a.getAvatar(), Avatar.class, "avatarData", new AvatarData());
        set(a.getAvatar(), Avatar.class, "extraAbilityEmbryos", new HashSet<String>());
        var land = a.getAbilityControlBlock();
        var normal = team.getAbilityControlBlock();
        assertTrue(
                land.getAbilityEmbryoListList().stream()
                        .noneMatch(
                                e ->
                                        e.getAbilityNameHash() == Utils.abilityHash("SceneAbility_DiveVolume")
                                                || e.getAbilityNameHash()
                                                        == Utils.abilityHash("Ability_Avatar_Dive_SealEcho")));
        team.updateDiveState(allocate(EntityAvatar.class), motion);
        assertFalse(team.isDiving());
        team.updateDiveState(a, motion);
        assertTrue(team.isDiving());
        var diving = a.getAbilityControlBlock();
        assertEquals(
                land.getAbilityEmbryoListList(),
                diving.getAbilityEmbryoListList().subList(0, land.getAbilityEmbryoListCount()));
        assertTrue(diving.getAbilityEmbryoListCount() > land.getAbilityEmbryoListCount());
        assertEquals(
                normal.getAbilityEmbryoListCount() + 1,
                team.getAbilityControlBlock().getAbilityEmbryoListCount());
        assertEquals(81, Protocol48.outbound(new PacketAbilityChangeNotify(a)).getOpcode());
        team.updateDiveState(a, 10);
        assertEquals(diving, a.getAbilityControlBlock());
        team.updateDiveState(a, 14);
        assertEquals(land, a.getAbilityControlBlock());
        assertEquals(normal, team.getAbilityControlBlock());
        team.updateDiveState(a, motion);
        team.resetDiveState();
        assertEquals(land, a.getAbilityControlBlock());
    }
}
