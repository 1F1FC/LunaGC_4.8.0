package emu.grasscutter.net.proto48;

import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.trial.TrialAvatarTemplateData;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.FightProperty;
import emu.grasscutter.game.props.WeaponType;
import emu.grasscutter.net.proto.AvatarInfoOuterClass.AvatarInfo;
import java.util.Comparator;
import java.util.Objects;

/** Detached trial avatars for the 4.8 theatre selection dialog. */
final class RoleCombatTrialPreview48 {
    private RoleCombatTrialPreview48() {}

    // Combat can call Avatar.save() for HP, energy and logout. These mirrors
    // never belong to the persistent avatar collection, even for an owned character.
    private static final class Trial extends Avatar {
        Trial(int avatarId) {
            super(avatarId);
        }

        @Override
        public void save() {}
    }

    static AvatarInfo snapshot(Avatar avatar) {
        return avatar.toProto().toBuilder()
                .clearPendingPromoteRewardList()
                .setTrialAvatarInfo(avatar.toTrialInfo())
                .build();
    }

    // Once the preview has been serialized, reassign both the avatar and equipment
    // GUIDs. Retain the actual combat object with the same GUIDs published by 920.
    static AvatarInfo mirror(Player player, Avatar avatar) {
        avatar.setAvatarType(3);
        avatar.setOwner(player);
        avatar.getEquips().values().forEach(item -> item.setOwner(player));
        return snapshot(avatar);
    }

    static Avatar build(Player player, int trialId) {
        var trial =
                Objects.requireNonNull(GameData.getTrialAvatarDataMap().get(trialId), "Trial missing");
        var params = trial.getTrialAvatarParamList();
        var data =
                Objects.requireNonNull(
                        GameData.getAvatarDataMap().get(params.get(0).intValue()), "Avatar missing");
        int level = params.get(1);
        // The 4.8 templates have level breakpoints at 65, 75 and 85, but schedule 4 uses level 80.
        var template =
                GameData.getTrialAvatarTemplateDataMap().values().stream()
                        .filter(row -> row.getTrialAvatarLevel() <= level)
                        .max(Comparator.comparingInt(TrialAvatarTemplateData::getTrialAvatarLevel))
                        .orElseThrow(
                                () -> new IllegalStateException("Missing trial template for level " + level));

        // Avoid setTrialAvatarInfo/equipTrialItems. Those paths save skill changes, spawn entities
        // or send equipment updates. Calculate stats before assigning the temporary GUIDs.
        var avatar = new Trial(data.getId());
        avatar.setAvatarType(2);
        avatar.setTrialAvatarId(trialId);
        avatar.setLevel(level);
        avatar.setPromoteLevel(Avatar.getMinPromoteLevel(level));
        var weapon = new GameItem(weaponId(data.getWeaponType()));
        weapon.setLevel(level);
        weapon.setPromoteLevel(GameItem.getMinPromoteLevel(level));
        avatar.getEquips().put(weapon.getEquipSlot(), weapon);

        for (int relicId : template.getTrialReliquaryList()) {
            var spec =
                    Objects.requireNonNull(
                            GameData.getTrialReliquaryDataMap().get(relicId), "Missing trial relic " + relicId);
            var item =
                    Objects.requireNonNull(
                            GameData.getItemDataMap().get(spec.getReliquaryId()),
                            "Missing relic item " + spec.getReliquaryId());
            var relic = new GameItem(item);
            relic.setLevel(spec.getLevel());
            relic.setMainPropId(spec.getMainPropId());
            // GameItem normally rolls random substats. Only use the template rolls here.
            relic.getAppendPropIdList().clear();
            relic.getAppendPropIdList().addAll(spec.getAppendPropList());
            avatar.getEquips().put(relic.getEquipSlot(), relic);
        }

        if (avatar.getWeapon() == null
                || avatar.getEquips().size() != 6
                || template.getTrialAvatarSkillLevel() <= 0) {
            throw new IllegalStateException("Incomplete theatre trial equipment or skill template");
        }
        avatar.recalcStats();
        if (!(avatar.getFightProperty(FightProperty.FIGHT_PROP_MAX_HP) > 0)) {
            throw new IllegalStateException("Trial avatar has no HP");
        }

        avatar
                .getSkillDepot()
                .getSkillsAndEnergySkill()
                .forEach(skill -> avatar.setSkillLevel(skill, template.getTrialAvatarSkillLevel()));
        avatar.setOwner(player);
        avatar.getEquips().values().forEach(item -> item.setOwner(player));
        return avatar;
    }

    // The bundled trial rows specify only avatar ID and level. Use matching weapons that can
    // reach level 80, independent of the player's inventory.
    private static int weaponId(WeaponType type) {
        return switch (type) {
            case WEAPON_SWORD_ONE_HAND -> 11401;
            case WEAPON_CATALYST -> 14401;
            case WEAPON_BOW -> 15401;
            case WEAPON_POLE -> 13401;
            case WEAPON_CLAYMORE -> 12401;
            default -> throw new IllegalArgumentException("Unsupported trial weapon type " + type);
        };
    }
}
