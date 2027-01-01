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

/** Playable fallback for the four Metropole Trials missing their encounter groups. */
final class FairyTalesTrial48 extends KillMonsterCountTrigger {
    private static final int KEY = 70360010, START = 7;

    // Local compatibility rosters, not the official wave scripts. The 4.8 gallery data
    // identifies the first group of each arena, but has no enemy lists.
    private record Arena(int dungeonId, int sceneId, int groupId, List<Integer> first, List<Integer> second) {}
    private static final Map<Integer, Arena> ARENAS = Map.of(
            1, new Arena(9113, 47817, 247817001,
                    List.of(25010101, 25010301, 25010401, 25010201), List.of(25010701, 25060101, 25010701)),
            2, new Arena(9114, 47818, 247818001,
                    List.of(26030101, 26030101), List.of(26040101, 26030101)),
            3, new Arena(9115, 47819, 247819001,
                    List.of(24060101, 24061201, 24060101), List.of(24060801, 24061001)),
            4, new Arena(9116, 47820, 247820001,
                    List.of(24020201, 24020301, 24020401), List.of(24010101, 24010301)));

    private final DungeonManager manager;
    private final Scene scene;
    private final Player host;
    private final Arena arena;
    private final Selection selection;
    private final Position center;
    private final Set<Integer> remaining = new HashSet<>();
    private EntityGadget key;
    private WorldChallenge battle;
    private boolean secondHalf;

    private FairyTalesTrial48(DungeonManager manager, Player host, Arena arena) {
        this.manager = manager;
        this.scene = manager.getScene();
        this.host = host;
        this.arena = arena;
        this.selection = manager.getFairyTalesCombat();
        // All four spawn at (100, floor, 85.4) looking along +Z. Keep the native floor height.
        var config = scene.getScriptManager().getConfig();
        var spawn = config != null ? config.born_pos : manager.getDungeonData().getStartPosition();
        this.center = new Position(100f, spawn.getY(), 100f);
    }

    static FairyTalesTrial48 install(DungeonManager manager, Player host) {
        var scene = manager.getScene();
        var arena = ARENAS.get(manager.getFairyTalesCombat().levelId());
        if (arena == null || arena.dungeonId() != manager.getDungeonData().getId()
                || arena.sceneId() != scene.getId() || scene.getDungeonManager() != manager
                || host.getScene() != scene || host.isInMultiplayer() || scene.getChallenge() != null)
            return null;
        // Never install a second key over supplied encounter scripts or a live worktop.
        if (scene.getEntities().values().stream().anyMatch(e -> e instanceof EntityGadget g && g.getGadgetId() == KEY)
                || DailyDungeonCompatibility.hasNativeChallengeObjects(scene)) return null;
        var keyData = GameData.getGadgetDataMap().get(KEY);
        if (keyData == null || keyData.getType() != EntityType.Worktop
                || !keyData.isInteractive() || !hasMonsters(arena.first()) || !hasMonsters(arena.second())) {
            Grasscutter.getLogger().warn("[FairyCombat] Missing challenge resources in scene {}", scene.getId());
            return null;
        }
        var trial = new FairyTalesTrial48(manager, host, arena);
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
        Grasscutter.getLogger().info("[FairyCombat] Ready scene={} key={} option={} pos={}",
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
            int total = arena.first().size() + arena.second().size();
            var wave = createWave(group, arena.first(), 1002);
            battle = new WorldChallenge(scene, group, 1, 1, List.of(total, group.id), 0, total, List.of(this));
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
            double angle = Math.toRadians((i - (roster.size() - 1) / 2.0) * 36);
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
        Grasscutter.getLogger().info("[FairyCombat] Started scene={} half={} enemies={} level={}",
                scene.getId(), secondHalf ? 2 : 1, enemies.size(), selection.monsterLevel());
    }

    @Override
    public void onMonsterDeath(WorldChallenge challenge, EntityMonster monster) {
        synchronized (scene) {
            if (!present() || battle != challenge || scene.getChallenge() != battle
                    || !remaining.remove(monster.getId())) return;
            super.onMonsterDeath(challenge, monster);
            if (secondHalf || !remaining.isEmpty() || !challenge.inProgress()) return;
            if (!host.getTeamManager().switchSceneTeam(selection.secondTeam())) {
                challenge.fail();
                return;
            }
            secondHalf = true;
            spawn(createWave(challenge.getGroup(), arena.second(), 1102));
        }
    }

    @Override
    public void onFinish(WorldChallenge challenge) {
        synchronized (scene) {
            if (battle != challenge || !present()) return;
            remaining.clear();
            if (challenge.isSuccess()) {
                // Dungeon pass condition 51 runs before onFinish.
                Grasscutter.getLogger().info("[FairyCombat] Finished scene={} defeated={} settled={}",
                        scene.getId(), challenge.getScore().get(), manager.isFinishedSuccessfully());
                return;
            }
            removeParticles();
            if (secondHalf) host.getTeamManager().switchSceneTeam(selection.firstTeam());
            secondHalf = false;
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
        // Same-scene retries must start with the first team. On exit the next scene
        // clears this temporary lineup and restores the saved world character.
        var teams = player.getTeamManager();
        teams.cancelSceneTeam();
        if (player.getWorld() != null) teams.prepareSceneTeam(scene.getId(), selection.firstTeam());
    }
}
