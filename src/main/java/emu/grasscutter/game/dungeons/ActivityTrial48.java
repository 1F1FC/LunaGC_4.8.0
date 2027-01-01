package emu.grasscutter.game.dungeons;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.activity.FairyTalesCombat48.Selection;
import emu.grasscutter.game.dungeons.challenge.WorldChallenge;
import emu.grasscutter.game.dungeons.challenge.trigger.KillMonsterCountTrigger;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.entity.gadget.GadgetWorktop;
import emu.grasscutter.game.inventory.MaterialType;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.EntityType;
import emu.grasscutter.game.props.ItemUseOp;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.scripts.constants.ScriptGadgetState;
import emu.grasscutter.scripts.data.*;
import java.util.*;

/** Fallback encounters for Metropole Trials and Recharge Disk when the local Lua groups are missing. */
final class ActivityTrial48 extends KillMonsterCountTrigger {
    private static final int KEY = 70360010, START = 7;

    // Local compatibility rosters, not the official wave scripts. The 4.8 gallery data
    // identifies the first group of each arena, but has no enemy lists.
    private record Arena(int sceneId, int groupId, List<List<Integer>> waves) {}
    private static Arena arena(int scene, List<Integer> first, List<Integer> second) {
        return new Arena(scene, 200000001 + scene * 1000, List.of(first, second));
    }

    private static Arena disk(int scene, List<Integer> first, List<Integer> second, List<Integer> third) {
        return new Arena(scene, 200000001 + scene * 1000, List.of(first, second, third));
    }

    private static final Map<Integer, Arena> ARENAS = Map.of(
            9113, arena(47817, List.of(25010101, 25010301, 25010401, 25010201), List.of(25010701, 25060101, 25010701)),
            9114, arena(47818, List.of(26030101, 26030101), List.of(26040101, 26030101)),
            9115, arena(47819, List.of(24060101, 24061201, 24060101), List.of(24060801, 24061001)),
            9116, arena(47820, List.of(24020201, 24020301, 24020401), List.of(24010101, 24010301)),
            9121, disk(47741, List.of(25010101, 25010201, 25010301), List.of(26030101, 26040101), List.of(24010101, 24010301)),
            9122, disk(47742, List.of(24060101, 24061201), List.of(25010701, 25060101, 25010701), List.of(24020201, 24020301)),
            9123, disk(47743, List.of(26030101, 26030101), List.of(24060801, 24061001), List.of(26040101, 26030101)),
            9124, disk(47744, List.of(25010301, 25010401, 25010101), List.of(24020201, 24020401), List.of(24010101, 24010301)),
            9125, disk(47745, List.of(24020301, 24020401), List.of(24060101, 24061201, 24060101), List.of(24060801, 24061001)),
            9126, disk(47746, List.of(26030101, 26040101), List.of(25010701, 25060101, 25010701), List.of(24010101, 24010301)));

    private final DungeonManager manager;
    private final Scene scene;
    private final Player host;
    private final Arena arena;
    private final Selection selection;
    private final Position center;
    private final Set<Integer> remaining = new HashSet<>();
    private EntityGadget key;
    private WorldChallenge battle;
    private int round;

    private ActivityTrial48(DungeonManager manager, Player host, Arena arena) {
        this.manager = manager;
        this.scene = manager.getScene();
        this.host = host;
        this.arena = arena;
        this.selection = manager.getFairyTalesCombat();
        // Metropole faces +Z, Recharge Disk faces +X. Keep the scene floor height.
        var config = scene.getScriptManager().getConfig();
        var spawn = config != null ? config.born_pos : manager.getDungeonData().getStartPosition();
        this.center = selection == null ? spawn.clone().addX(12f) : new Position(100f, spawn.getY(), 100f);
    }

    static ActivityTrial48 install(DungeonManager manager, Player host) {
        var scene = manager.getScene();
        var arena = ARENAS.get(manager.getDungeonData().getId());
        if (arena == null || (arena.waves().size() == 3) != (manager.getRechargeDisk() != null)
                || arena.sceneId() != scene.getId() || scene.getDungeonManager() != manager
                || host.getScene() != scene || host.isInMultiplayer() || scene.getChallenge() != null)
            return null;
        // Never install a second key over supplied encounter scripts or a live worktop.
        if (scene.getEntities().values().stream().anyMatch(e -> e instanceof EntityGadget g && g.getGadgetId() == KEY)
                || DailyDungeonCompatibility.hasNativeChallengeObjects(scene)) return null;
        var keyData = GameData.getGadgetDataMap().get(KEY);
        if (keyData == null || keyData.getType() != EntityType.Worktop
                || !keyData.isInteractive() || !arena.waves().stream().allMatch(ActivityTrial48::hasMonsters)) {
            Grasscutter.getLogger().warn("[ActivityTrial] Missing challenge resources in scene {}", scene.getId());
            return null;
        }
        var trial = new ActivityTrial48(manager, host, arena);
        trial.spawnKey();
        return trial;
    }

    private static boolean hasMonsters(List<Integer> roster) {
        for (int id : roster) {
            var data = GameData.getMonsterDataMap().get(id);
            if (data == null || (data.getAffix() != null
                    && !GameData.getMonsterAffixDataMap().keySet().containsAll(data.getAffix()))) return false;
        }
        return true;
    }

    private void spawnKey() {
        var device = new EntityGadget(scene, KEY, center.clone(), new Position());
        device.setGroupId(arena.groupId());
        device.setConfigId(1001);
        device.setState(ScriptGadgetState.GearStop);
        device.buildContent();
        var worktop = (GadgetWorktop) device.getContent();
        worktop.addWorktopOptions(new int[]{START});
        worktop.setOnSelectWorktopOptionEvent((content, option) -> {
            if (option == START) begin(device);
            return false; // begin removes exactly this worktop on success.
        });
        key = device;
        scene.addEntity(device);
        Grasscutter.getLogger().info("[ActivityTrial] Ready scene={} key={} option={} pos={}",
                scene.getId(), key.getId(), START, center);
    }

    private boolean present() {
        return host.getScene() == scene && scene.getDungeonManager() == manager
                && host.getSceneLoadState() == Player.SceneLoadState.LOADED
                && scene.getPlayers().size() == 1 && scene.getPlayers().contains(host);
    }

    private void begin(EntityGadget device) {
        synchronized (scene) {
            if (!present() || device != key || !scene.isInScene(device) || battle != null
                    || scene.getChallenge() != null || manager.isFinishedSuccessfully()
                    || !(host.getPosition().computeDistance(center) <= 6)) return;
            var group = SceneGroup.of(arena.groupId());
            group.monsters = new HashMap<>();
            int total = arena.waves().stream().mapToInt(List::size).sum();
            var wave = createWave(group, arena.waves().get(0), 1002);
            // Challenge type 1 counts kills. Pass config 159 requires challenge index 101.
            int index = selection == null ? 101 : 1;
            battle = new WorldChallenge(scene, group, 1, index, List.of(total, group.id), 0, total, List.of(this));
            scene.setChallenge(battle);
            scene.removeEntity(device, VisionType.VISION_TYPE_REMOVE);
            key = null;
            battle.start();
            spawn(wave);
        }
    }

    private List<EntityMonster> createWave(SceneGroup group, List<Integer> roster, int base) {
        var enemies = new ArrayList<EntityMonster>();
        for (int i = 0; i < roster.size(); i++) {
            int id = roster.get(i);
            // A shallow arc on the far side of the central platform, facing the entrance.
            double angle = Math.toRadians((selection == null ? 90 : 0) + (i - (roster.size() - 1) / 2.0) * 36);
            var pos = center.clone().addX((float) (5 * Math.sin(angle))).addZ((float) (5 * Math.cos(angle)));
            var monster = new EntityMonster(scene, GameData.getMonsterDataMap().get(id), pos,
                    new Position(0, 180 + (float) Math.toDegrees(angle), 0), manager.getLevelForMonster(id));
            monster.setGroupId(group.id);
            monster.setConfigId(base + i);
            var definition = new SceneMonster();
            definition.config_id = monster.getConfigId();
            group.monsters.put(definition.config_id, definition);
            enemies.add(monster);
        }
        return enemies;
    }

    private void spawn(List<EntityMonster> enemies) {
        for (var monster : enemies) remaining.add(monster.getId());
        scene.addEntities(enemies);
        Grasscutter.getLogger().info("[ActivityTrial] Started scene={} round={} enemies={} level={}",
                scene.getId(), round + 1, enemies.size(), enemies.get(0).getLevel());
    }

    @Override
    public void onMonsterDeath(WorldChallenge challenge, EntityMonster monster) {
        synchronized (scene) {
            if (!present() || battle != challenge || scene.getChallenge() != battle
                    || !remaining.remove(monster.getId())) return;
            super.onMonsterDeath(challenge, monster);
            if (round + 1 >= arena.waves().size() || !remaining.isEmpty() || !challenge.inProgress()) return;
            if (!switchTeam(round + 1)) {
                challenge.fail();
                return;
            }
            round++;
            spawn(createWave(challenge.getGroup(), arena.waves().get(round), 1002 + round * 100));
        }
    }

    private boolean switchTeam(int index) {
        if (manager.getRechargeDisk() != null) return manager.getRechargeDisk().switchRound(host, index);
        return host.getTeamManager().switchSceneTeam(index == 0 ? selection.firstTeam() : selection.secondTeam());
    }

    @Override
    public void onFinish(WorldChallenge challenge) {
        synchronized (scene) {
            if (battle != challenge || !present()) return;
            remaining.clear();
            if (challenge.isSuccess()) {
                // The dungeon pass check runs before onFinish.
                Grasscutter.getLogger().info("[ActivityTrial] Finished scene={} defeated={} settled={}",
                        scene.getId(), challenge.getScore().get(), manager.isFinishedSuccessfully());
                return;
            }
            removeParticles();
            if (round != 0) switchTeam(0);
            round = 0;
            battle = null;
            scene.setChallenge(null);
            spawnKey();
        }
    }

    // The same scene instance survives a retry. Do not carry uncollected energy into the next run.
    private void removeParticles() {
        var particles = scene.getEntities().values().stream()
                .filter(e -> e instanceof EntityItem item && isEnergyParticle(item))
                .toList();
        if (!particles.isEmpty()) scene.removeEntities(particles, VisionType.VISION_TYPE_REMOVE);
    }

    private static boolean isEnergyParticle(EntityItem item) {
        var data = item.getItemData();
        return data.getMaterialType() == MaterialType.MATERIAL_ADSORBATE && data.getItemUse() != null
                && data.getItemUse().stream().anyMatch(use -> use.getUseOp() == ItemUseOp.ITEM_USE_ADD_ALL_ENERGY
                        || use.getUseOp() == ItemUseOp.ITEM_USE_ADD_ELEM_ENERGY);
    }

    // Scene.removePlayer holds the scene lock. A cancelled teleport never reaches here.
    void leave(Player player) {
        if (player != host) return;
        if (key != null) scene.removeEntity(key, VisionType.VISION_TYPE_REMOVE);
        key = null;
        if (battle != null && scene.getChallenge() == battle) {
            battle.setProgress(false);
            scene.getScriptManager().removeMonstersInGroup(battle.getGroup());
            scene.setChallenge(null);
        }
        if (battle != null) removeParticles();
        remaining.clear();
    }
}
