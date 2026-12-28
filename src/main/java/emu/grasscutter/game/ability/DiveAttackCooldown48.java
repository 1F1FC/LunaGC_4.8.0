package emu.grasscutter.game.ability;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.entity.EntityAvatar;
import emu.grasscutter.game.entity.EntityMonster;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto.AbilityInvokeEntryOuterClass.AbilityInvokeEntry;
import emu.grasscutter.net.proto.AttackResultOuterClass.AttackResult;
import emu.grasscutter.net.proto.ForwardTypeOuterClass.ForwardType;
import emu.grasscutter.net.proto48.SharedCooldown48;
import emu.grasscutter.utils.Utils;

/** Tracks one local underwater normal attack. The 4.8 client owns the actual cooldown queue. */
public final class DiveAttackCooldown48 {
    private static final int SKILL = 20046; // shareCDID is also 20046
    private static final int ABILITY = Utils.abilityHash("ActivityAbility_Absorb_Shoot");

    // ConfigAbility_Activity_Absorb_Shoot, ordinal modifier IDs, third onAdded action.
    private static final int SHORT_START = 98531;
    private static final int LONG_START = 98507;
    private static final int HAS_TARGET = 23, HAS_TARGET_LONG = 24;
    private static final int NO_TARGET = 26, NO_TARGET_LONG = 27;

    private int aimingCaster;
    private int caster;
    private int ability;
    private boolean targeted;
    private long expiresAt;

    public synchronized void reset() {
        aimingCaster = caster = ability = 0;
        targeted = false;
        expiresAt = 0;
    }

    public synchronized void onSkillStart(int casterId, int skillId) {
        // Aimed shots can spend several seconds here before the player actually fires.
        aimingCaster = skillId == SKILL ? casterId : 0;
    }

    public synchronized void onRelease(EntityAvatar avatar, AbilityInvokeEntry invoke) {
        var head = invoke.getHead();
        int action = head.getLocalId();
        if ((action != SHORT_START && action != LONG_START)
                || invoke.getArgumentTypeValue() != 0
                || invoke.getForwardType() != ForwardType.FORWARD_TYPE_ONLY_SERVER
                || head.getInstancedAbilityId() <= 0
                || head.getModifierConfigLocalId() != (action == SHORT_START ? 28 : 25)) return;

        // Dynamic abilities installed after diving can have a different instance ID from
        // their embryo. A matching cast also identifies the shot in that case.
        if (aimingCaster != avatar.getId()
                && avatar.getAbilityControlBlock().getAbilityEmbryoListList().stream()
                        .noneMatch(
                                e ->
                                        e.getAbilityId() == head.getInstancedAbilityId()
                                                && e.getAbilityNameHash() == ABILITY)) return;

        var skill = GameData.getAvatarSkillDataMap().get(SKILL);
        long duration = skill == null ? 1500 : Math.round(skill.getCdTime() * 1000);
        aimingCaster = 0;
        caster = avatar.getId();
        ability = head.getInstancedAbilityId();
        targeted = false;
        expiresAt = System.currentTimeMillis() + duration;
    }

    public synchronized void onModifier(int entityId, int abilityId, int modifier) {
        if (caster == 0 || entityId != caster || abilityId != ability) return;
        if (modifier == NO_TARGET || modifier == NO_TARGET_LONG) reset();
        else if (modifier == HAS_TARGET || modifier == HAS_TARGET_LONG) targeted = true;
    }

    public synchronized void onHit(Player player, AttackResult hit) {
        if (caster == 0 || hit.getAttackerId() != caster) return;
        var avatar = player.getTeamManager().getCurrentAvatarEntity();
        var scene = player.getScene();
        if (System.currentTimeMillis() >= expiresAt
                || avatar == null
                || avatar.getId() != caster
                || scene == null
                || scene.getEntityById(caster) != avatar) {
            reset();
            return;
        }

        int source = hit.getAbilityIdentifier().getInstancedAbilityId();
        if (source == 0 ? !targeted : source != ability) return;
        if (!(scene.getEntityById(hit.getDefenseId()) instanceof EntityMonster)) return;

        // Replace only this group's predicted timer. Extra Arkhe hits must not start it again.
        var packet = new SharedCooldown48(SKILL, expiresAt);
        reset();
        player.sendPacket(packet);
    }
}
