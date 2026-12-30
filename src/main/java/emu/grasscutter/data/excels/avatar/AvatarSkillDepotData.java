package emu.grasscutter.data.excels.avatar;

import emu.grasscutter.data.*;
import emu.grasscutter.data.ResourceLoader.AvatarConfig;
import emu.grasscutter.data.ResourceType.LoadPriority;
import emu.grasscutter.data.binout.AbilityEmbryoEntry;
import emu.grasscutter.game.props.ElementType;
import emu.grasscutter.utils.Utils;
import it.unimi.dsi.fastutil.ints.*;
import java.util.*;
import java.util.stream.IntStream;
import lombok.Getter;

@ResourceType(name = "AvatarSkillDepotExcelConfigData.json", loadPriority = LoadPriority.HIGH)
@Getter
public class AvatarSkillDepotData extends GameResource {
    @Getter(onMethod_ = @Override)
    private int id;

    private int energySkill;
    private int attackModeSkill;

    private List<Integer> skills;
    private List<Integer> subSkills;
    private List<String> extraAbilities;
    private List<Integer> talents;
    private List<InherentProudSkillOpens> inherentProudSkillOpens;

    private String talentStarName;
    private String skillDepotAbilityGroup;

    // Transient
    private AvatarSkillData energySkillData;
    private ElementType elementType;
    private IntList abilities;
    private int talentCostItemId;

    public void setAbilities(AbilityEmbryoEntry info) {
        var names = playerAbilities48(info);
        this.abilities = new IntArrayList(names.length);
        for (String ability : names) {
            this.abilities.add(Utils.abilityHash(ability));
        }
    }

    private static String[] playerAbilities48(AbilityEmbryoEntry info) {
        var names = info.getAbilities();
        if (!"Avatar_Player_AbilityGroup_Boy_Water".equals(info.getName())
                && !"Avatar_Player_AbilityGroup_Girl_Water".equals(info.getName())) return names;

        // The 4.8 server pack references two nonexistent Hydro burst helpers.
        // Both Travelers share the three helpers below. Keep the individual attack
        // and only repair packs with these stale references.
        var water = new LinkedHashSet<>(Arrays.asList(names));
        if (!water.removeAll(
                List.of(
                        "Avatar_Player_Water_ElementalBurst_CameraExit",
                        "Avatar_Player_Water_ElementalBurst_WeaponDisplay"))) return names;
        water.add("Avatar_PlayerBoy_Core_Heal");
        water.add("Avatar_PlayerBoy_Water_WeaponHide");
        water.add("Avatar_PlayerBoy_ElementalArt_Water_ElemBall");
        return water.toArray(String[]::new);
    }

    @Override
    public void onLoad() {
        // Set energy skill data
        this.energySkillData = GameData.getAvatarSkillDataMap().get(this.energySkill);
        if (this.energySkillData != null) {
            this.elementType = this.energySkillData.getCostElemType();
        } else {
            this.elementType = ElementType.None;
        }
        // Set embryo abilities (if player skill depot)
        if (getSkillDepotAbilityGroup() != null && getSkillDepotAbilityGroup().length() > 0) {
            AvatarConfig config = GameDepot.getPlayerAbilities().get(getSkillDepotAbilityGroup());

            if (config != null) {
                this.setAbilities(
                        new AbilityEmbryoEntry(
                                getSkillDepotAbilityGroup(),
                                config.abilities.stream().map(Object::toString).toArray(String[]::new)));
            }
        }

        // Get constellation item from GameData
        Optional.ofNullable(this.talents)
                .map(talents -> talents.get(0))
                .map(i -> GameData.getAvatarTalentDataMap().get((int) i))
                .map(talentData -> talentData.getMainCostItemId())
                .ifPresent(itemId -> this.talentCostItemId = itemId);
    }

    public IntStream getSkillsAndEnergySkill() {
        return IntStream.concat(this.skills.stream().mapToInt(i -> i), IntStream.of(this.energySkill))
                .filter(skillId -> skillId > 0);
    }

    @Getter
    public static class InherentProudSkillOpens {
        private int proudSkillGroupId;
        private int needAvatarPromoteLevel;
    }
}
