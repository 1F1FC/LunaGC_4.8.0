package emu.grasscutter.game.world;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.dungeons.challenge.WorldChallenge;
import emu.grasscutter.game.dungeons.challenge.trigger.KillMonsterCountTrigger;
import emu.grasscutter.game.entity.EntityMonster;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.FightProperty;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.net.proto48.ActivityEntryMessages48;
import emu.grasscutter.scripts.data.SceneGroup;
import emu.grasscutter.scripts.data.SceneMonster;
import java.util.*;

/** Theatre fights for scenes without encounter scripts. */
public final class RoleCombatBattle48 extends WorldChallenge {
    // One wave per 4.8 monster preview. The original wave scripts are absent.
    private static final Map<Integer, List<Integer>> ENEMIES =
            Map.ofEntries(
                    Map.entry(121, List.of(24010101, 24020401, 24020201, 24020301)),
                    Map.entry(122, List.of(24030201, 24010301)),
                    Map.entry(123, List.of(22050201, 22010101, 21030201, 20011301)),
                    Map.entry(124, List.of(24066201, 24065101, 24065401)),
                    Map.entry(
                            125,
                            List.of(
                                    26120101, 26120201, 26120401, 26120301, 26090201, 26090601, 26090501, 26090101,
                                    26090401)),
                    Map.entry(
                            127, List.of(25100202, 25100101, 25080101, 25080201, 25080301, 25030201, 25210101)),
                    Map.entry(128, List.of(23060201, 23010301, 23010601, 23010501)),
                    Map.entry(129, List.of(24061201, 24061001, 24060101)),
                    Map.entry(130, List.of(22110101, 22110201)),
                    Map.entry(131, List.of(26040101, 26030101)),
                    Map.entry(81, List.of(26180101)),
                    Map.entry(
                            133, List.of(25070101, 25020201, 25030201, 25060101, 25030301, 25010701, 23020101)),
                    Map.entry(
                            134, List.of(25210501, 25210201, 25310301, 25210401, 25210301, 25310101, 25310201)),
                    Map.entry(
                            135,
                            List.of(
                                    26120101, 26090501, 26120301, 26120201, 20010901, 20011101, 26090601, 26120401,
                                    26090401, 26090901, 26091001)),
                    Map.entry(136, List.of(24020401, 24020101, 24020301, 24020201)),
                    Map.entry(137, List.of(24010101, 20011101)),
                    Map.entry(139, List.of(24065101, 24065201, 24065401, 24065701)),
                    Map.entry(140, List.of(24020401, 24020101, 24020301, 24020201)),
                    Map.entry(
                            141, List.of(20050201, 20050301, 20050701, 20050601, 20050501, 20050401, 20050801)),
                    Map.entry(
                            142,
                            List.of(
                                    20060501, 20060601, 20060301, 20010701, 20010601, 20011301, 20011201, 20010501)),
                    Map.entry(143, List.of(22050201, 22040201)),
                    Map.entry(79, List.of(26170101)),
                    Map.entry(145, List.of(26050601, 26051001, 26051101)),
                    Map.entry(146, List.of(24030101, 24010201)),
                    Map.entry(147, List.of(24060801, 24061001, 24060901, 24060201)),
                    Map.entry(148, List.of(22030201, 22010101)),
                    Map.entry(149, List.of(26100101, 26100201)),
                    Map.entry(47, List.of(24030301)));

    private static final Map<Integer, List<Integer>> MONSTER_LEVELS =
            Map.of(
                    5, List.of(74, 74, 79),
                    6, List.of(79, 79, 84, 84, 84, 89),
                    7, List.of(84, 84, 89, 89, 89, 91, 91, 94));

    private static boolean ready(Player player, Scene scene, RoleCombatSession48.Run run) {
        return run != null
                && run.hasSelection()
                && RoleCombatRoom48.isOpen(player)
                && player.getScene() == scene
                && player.getSceneId() == scene.getId()
                && scene.getId() == RoleCombatRoom48.stage(run.difficulty())
                && player.getSceneLoadState() == Player.SceneLoadState.LOADED
                && scene.getDungeonManager() != null
                && !scene.getWorld().isMultiplayer()
                && scene.getPlayers().contains(player);
    }

    public static boolean replay(Player player, boolean afterFinish) {
        var scene = player.getScene();
        if (scene == null || !RoleCombatRoom48.isStage(scene.getId())) return false;
        // Use the same session -> scene lock order as surrender and event selection.
        synchronized (player.getRoleCombatSession()) {
            var run = ActivityEntryMessages48.currentRun(player);
            synchronized (scene) {
                if (!ready(player, scene, run)
                        || run.pickedId() != 0
                        || player.getTeamManager().getRoleCombatTeam() == null) return false;
                var challenge = scene.getChallenge();
                if (challenge != null && !(challenge instanceof RoleCombatBattle48)) return false;
                if (afterFinish && challenge != null && challenge.inProgress()) return false;
                // No changes until the teleport event accepts the transfer. Scene.removePlayer
                // ends the old attempt, without converting a retry into a failed settlement.
                if (!RoleCombatRoom48.reloadStage(player, scene)) return false;
                player.getRoleCombatSession().discardVictory(player, run);
                if (challenge instanceof RoleCombatBattle48 battle) battle.restoreLineup();
                return true;
            }
        }
    }

    private record StartStats(Avatar avatar, float hp, float energy) {
        static StartStats capture(Avatar avatar) {
            var depot = avatar.getSkillDepot();
            float energy =
                    depot == null || depot.getElementType() == null
                            ? 0
                            : avatar.getFightProperty(depot.getElementType().getCurEnergyProp());
            return new StartStats(
                    avatar, avatar.getFightProperty(FightProperty.FIGHT_PROP_CUR_HP), energy);
        }

        void restore() {
            avatar.setCurrentHp(hp);
            avatar.setFightProperty(FightProperty.FIGHT_PROP_CUR_HP, hp);
            // EntityAvatar reloads the stored value when the player selects this actor again.
            var depot = avatar.getSkillDepot();
            if (depot == null || depot.getElementType() == null) return;
            var prop = depot.getElementType().getCurEnergyProp();
            if (prop != null && avatar.getFightProperty(prop) != energy) {
                avatar.setCurrentEnergy(prop, energy);
            }
        }
    }

    private final List<StartStats> lineup;

    private void restoreLineup() {
        lineup.forEach(StartStats::restore);
    }

    public static int changeTeam(Player player, List<Integer> ids) {
        if (ids.size() != 4 || new HashSet<>(ids).size() != 4) return -1;
        var scene = player.getScene();
        var run = ActivityEntryMessages48.currentRun(player);
        if (scene == null) return -1;
        synchronized (scene) {
            if (!ready(player, scene, run) || run.won()) return RoleCombatSession48.SCHEDULE_NOT_MET;
            var teams = player.getTeamManager();
            var previous = teams.getRoleCombatTeam();
            if (previous != null && previous.getAvatars().equals(ids)) return 0;
            if (scene.getChallenge() != null || RoleCombatRoom48.stageProps(scene).isEmpty()) return -1;

            var lineup = new ArrayList<Avatar>();
            for (int id : ids) {
                var slot = run.playable(id);
                if (slot == null) return -1;
                var avatar = slot.trial() ? slot.trialAvatar() : player.getAvatars().getAvatarById(id);
                if (avatar == null || avatar.getGuid() != slot.guid() || avatar.getWeapon() == null)
                    return -1;
                lineup.add(avatar);
            }
            return teams.useRoleCombatTeam(lineup) ? 0 : -1;
        }
    }

    public static int begin(Player player) {
        var scene = player.getScene();
        var run = ActivityEntryMessages48.currentRun(player);
        if (scene == null) return -1;
        synchronized (scene) {
            if (!ready(player, scene, run) || run.won()) return RoleCombatSession48.SCHEDULE_NOT_MET;
            var teams = player.getTeamManager();
            if (teams.getRoleCombatTeam() == null || teams.getActiveTeam().size() != 4) return -1;
            if (scene.getChallenge() != null)
                return scene.getChallenge() instanceof RoleCombatBattle48
                                && scene.getChallenge().inProgress()
                        ? 0
                        : -1;
            var props = RoleCombatRoom48.stageProps(scene);
            int level = run.levels().get(run.selectedIndex());
            var roster = ENEMIES.get(level);
            if (props.isEmpty()
                    || roster == null
                    || roster.stream().anyMatch(id -> !GameData.getMonsterDataMap().containsKey(id))) {
                Grasscutter.getLogger().warn("[RoleCombat] Missing props or enemies for level {}", level);
                return -1;
            }

            int monsterLevel = MONSTER_LEVELS.get(run.difficulty()).get(run.act() - 1);
            var group = SceneGroup.of(RoleCombatRoom48.stageGroup(scene.getId()));
            group.monsters = new HashMap<>();
            var enemies = new ArrayList<EntityMonster>();
            for (int i = 0; i < roster.size(); i++) {
                // Centre the pack on the far side, spreading larger rosters around the stage.
                double degrees = (i - (roster.size() - 1) / 2.0) * Math.min(35, 360.0 / roster.size());
                double angle = Math.toRadians(degrees);
                var pos =
                        new Position((float) (9 * Math.sin(angle)), 56.70f, (float) (9 * Math.cos(angle)));
                var enemy =
                        new EntityMonster(
                                scene,
                                GameData.getMonsterDataMap().get(roster.get(i)),
                                pos,
                                new Position(0, (float) (180 + degrees), 0),
                                monsterLevel);
                enemy.setConfigId(1006 + i);
                enemy.setGroupId(group.id);
                var definition = new SceneMonster();
                definition.config_id = enemy.getConfigId();
                group.monsters.put(definition.config_id, definition);
                enemies.add(enemy);
            }

            var battle = new RoleCombatBattle48(scene, group, enemies, player);
            scene.setChallenge(battle);
            scene.removeEntities(props, VisionType.VISION_TYPE_REMOVE);
            ActivityEntryMessages48.galleryStarted(player, galleryId(scene));
            battle.start();
            scene.addEntities(enemies);
            Grasscutter.getLogger()
                    .info(
                            "[RoleCombat] Started level {} in scene {}, enemies={}, monsterLevel={}",
                            level,
                            scene.getId(),
                            enemies.size(),
                            monsterLevel);
            return 0;
        }
    }

    private static int galleryId(Scene scene) {
        return 72001 + scene.getId() - 48001;
    }

    private RoleCombatBattle48(
            Scene scene, SceneGroup group, List<EntityMonster> enemies, Player player) {
        super(
                scene,
                group,
                1,
                1,
                List.of(enemies.size(), group.id),
                0,
                enemies.size(),
                List.of(
                        new KillMonsterCountTrigger() {
                            private final Set<Integer> remaining =
                                    new HashSet<>(enemies.stream().map(EntityMonster::getId).toList());

                            @Override
                            public synchronized void onMonsterDeath(
                                    WorldChallenge challenge, EntityMonster monster) {
                                if (remaining.remove(monster.getId())) super.onMonsterDeath(challenge, monster);
                            }

                            @Override
                            public void onFinish(WorldChallenge challenge) {
                                synchronized (player.getRoleCombatSession()) {
                                    synchronized (scene) {
                                        if (scene.getChallenge() != challenge || player.getScene() != scene) return;
                                        ((RoleCombatBattle48) challenge).settle(player);
                                    }
                                }
                            }
                        }));
        lineup =
                player.getTeamManager().getActiveTeam().stream()
                        .map(entity -> StartStats.capture(entity.getAvatar()))
                        .toList();
    }

    private void settle(Player player) {
        var scene = getScene();
        var guids = lineup.stream().map(s -> s.avatar().getGuid()).toList();
        ActivityEntryMessages48.galleryStopped(player, galleryId(scene), isSuccess() ? 3 : 4);
        ActivityEntryMessages48.settleStage(player, isSuccess(), getFinishedTime(), guids);
        if (!isSuccess()) {
            restoreLineup();
            scene.setChallenge(null);
            RoleCombatRoom48.spawnStageProps(scene);
        }
    }

    void leave(Player player) {
        var scene = getScene();
        if (inProgress()) {
            setProgress(false);
            ActivityEntryMessages48.galleryStopped(player, galleryId(scene), 5);
            scene.getScriptManager().removeMonstersInGroup(getGroup());
        }
        if (scene.getChallenge() == this) scene.setChallenge(null);
    }
}
