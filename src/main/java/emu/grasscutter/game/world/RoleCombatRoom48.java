package emu.grasscutter.game.world;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.dungeons.DungeonManager;
import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.entity.GameEntity;
import emu.grasscutter.game.entity.gadget.GadgetContent;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.EnterReason;
import emu.grasscutter.game.quest.enums.QuestState;
import emu.grasscutter.game.world.data.TeleportProperties;
import emu.grasscutter.net.proto.EnterTypeOuterClass.EnterType;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.InteractTypeOuterClass.InteractType;
import emu.grasscutter.net.proto.QuestOuterClass.Quest;
import emu.grasscutter.net.proto.SceneGadgetInfoOuterClass.SceneGadgetInfo;
import emu.grasscutter.net.proto48.ActivityEntryMessages48;
import emu.grasscutter.server.event.player.PlayerTeleportEvent.TeleportType;
import emu.grasscutter.server.packet.send.PacketGadgetInteractRsp;
import emu.grasscutter.utils.FileUtils;
import java.nio.file.Files;
import java.util.*;

/** Theatre transfers and fallback props for the 4.8 scenes shipped without block scripts. */
public final class RoleCombatRoom48 {
    public static final int SCENE = 48000;
    public static final int OPEN_STATE = 4700;
    private static final int GROUP = 248000001;
    private static final int PAINTING = 70291287;
    private static final int ECHOES_OPEN_STATE = 4805;
    private static final int BOOK = 70350506;
    private static final int EDITOR = 70350507;
    private static final int KEY = 70350513;

    // The bundled scene3_group248001001.lua contains the stage transforms, but
    // is outside the dungeon block. Both props use the same pivot above the floor.
    private record StageProp(int gadgetId, int configId) {}

    private static final List<StageProp> STAGE_PROPS =
            List.of(new StageProp(KEY, 1001), new StageProp(EDITOR, 1028));

    private static boolean hasStageProps() {
        return STAGE_PROPS.stream()
                .allMatch(prop -> GameData.getGadgetDataMap().containsKey(prop.gadgetId()));
    }

    static int stageGroup(int scene) {
        return GROUP + (scene - SCENE) * 1000;
    }

    public static int dungeonId(int scene) {
        return switch (scene) {
            case SCENE -> 156;
            case 48001 -> 149;
            case 48002 -> 150;
            case 48003 -> 151;
            default -> 0;
        };
    }

    public static boolean isStage(int scene) {
        return scene >= 48001 && scene <= 48003;
    }

    // No original group scripts link opening encounters to the three combat layouts.
    // Use one layout per difficulty; keep encounter IDs independent of dungeon IDs.
    static int stage(int difficulty) {
        return switch (difficulty) {
            case 5 -> 48001;
            case 6 -> 48002;
            case 7 -> 48003;
            default -> 0;
        };
    }

    public static boolean enterRestRoom(Player player) {
        if (player.getSceneId() == SCENE) return true;
        boolean leavingStage = isStage(player.getSceneId());
        if (!transfer(player, SCENE)) return false;
        if (leavingStage) ActivityEntryMessages48.onStageExit(player);
        return true;
    }

    static boolean enterStage(Player player, int difficulty) {
        int target = stage(difficulty);
        if (target == 0
                || player.getSceneId() != SCENE
                || player.getWorld() == null
                || player.getWorld().isMultiplayer()
                || player.getScene() == null
                || player.getScene().getId() != SCENE
                || !hasStageProps()) {
            Grasscutter.getLogger()
                    .warn(
                            "[RoleCombat] Cannot enter stage from scene {}, difficulty={}",
                            player.getSceneId(),
                            difficulty);
            return false;
        }
        return transfer(player, target);
    }

    private static emu.grasscutter.data.excels.dungeon.DungeonData dungeon(int target) {
        var data = GameData.getDungeonDataMap().get(dungeonId(target));
        if (data == null
                || data.getSceneId() != target
                || !GameData.getSceneDataMap().containsKey(target)
                || (data.getPassCond() != 0
                        && !GameData.getDungeonPassConfigDataMap().containsKey(data.getPassCond()))) {
            Grasscutter.getLogger().warn("[RoleCombat] Missing resources for scene {}", target);
            return null;
        }
        return data;
    }

    static boolean returnAfterSurrender(Player player) {
        var scene = player.getScene();
        if (scene == null
                || scene.getId() != player.getSceneId()
                || player.getWorld() == null
                || player.getWorld().isMultiplayer()
                || player.getSceneLoadState() != Player.SceneLoadState.LOADED) return false;
        // 3116 queues the surrender page for LevelLoadFinish. Even from the book the
        // client needs a fresh entry token. Do not restore the old event page on exit.
        if (scene.getId() == SCENE) return reloadStage(player, scene);
        return isStage(scene.getId()) && transfer(player, SCENE);
    }

    static boolean reloadStage(Player player, Scene scene) {
        // A same-scene INTERNAL transfer preserves this Scene through removePlayer.
        // Restore its original lifetime so subsequent exits can unload it normally.
        boolean keep = scene.isDontDestroyWhenEmpty();
        try {
            if (!transfer(player, scene.getId())) return false;
            scene.setKilledMonsterCount(0);
            return true;
        } finally {
            scene.setDontDestroyWhenEmpty(keep);
        }
    }

    private static boolean transfer(Player player, int target) {
        var data = dungeon(target);
        var world = player.getWorld();
        if (data == null || world == null) return false;
        Position pos, rot;
        try {
            pos = data.getStartPosition();
            rot = data.getStartRotation();
        } catch (RuntimeException error) {
            Grasscutter.getLogger().warn("[RoleCombat] Cannot load spawn for scene {}", target, error);
            return false;
        }
        if (pos == null) {
            Grasscutter.getLogger().warn("[RoleCombat] No spawn in scene {}", target);
            return false;
        }
        var teleport =
                TeleportProperties.builder()
                        .sceneId(target)
                        .dungeonId(data.getId())
                        .teleportType(TeleportType.INTERNAL)
                        .enterReason(EnterReason.DungeonEnter)
                        .enterType(EnterType.ENTER_TYPE_DUNGEON)
                        .teleportTo(pos.clone())
                        .teleportRot(rot == null ? null : rot.clone())
                        .build();
        if (!world.transferPlayerToScene(player, teleport)) {
            Grasscutter.getLogger().warn("[RoleCombat] Transfer to scene {} was cancelled", target);
            return false;
        }
        var scene = player.getScene();
        scene.setDungeonManager(new DungeonManager(scene, data));
        // The lounge exits to the Knights' headquarters. Stages return to the lounge spawn.
        scene.setPrevScene(target == SCENE ? 1004 : SCENE);
        scene.setPrevScenePoint(target == SCENE ? 2 : 0);
        Grasscutter.getLogger().info("[RoleCombat] Entered scene {}, dungeon={}", target, data.getId());
        return true;
    }

    private static boolean hasSelectedStage(Player player) {
        var run = ActivityEntryMessages48.currentRun(player);
        return run != null
                && run.hasSelection()
                && !run.won()
                && stage(run.difficulty()) == player.getSceneId();
    }

    private static void loadStage(Player player, Scene scene) {
        if (!isOpen(player) || !hasSelectedStage(player)) return;
        int id = scene.getId();
        var data = dungeon(id);
        if (data == null || !hasStageProps()) return;
        synchronized (scene) {
            // A login in a saved dungeon recreates its scene without a DungeonManager.
            if (scene.getDungeonManager() == null) {
                scene.setDungeonManager(new DungeonManager(scene, data));
                scene.setPrevScene(SCENE);
                scene.setPrevScenePoint(0);
            }
            if (scene.getChallenge() instanceof RoleCombatBattle48) return;
            spawnStageProps(scene);
        }
    }

    static void spawnStageProps(Scene scene) {
        var added = new ArrayList<EntityGadget>();
        for (var prop : STAGE_PROPS) {
            if (scene.getEntities().values().stream()
                    .anyMatch(e -> e instanceof EntityGadget g && g.getGadgetId() == prop.gadgetId()))
                continue;
            var gadget =
                    new EntityGadget(
                            scene,
                            prop.gadgetId(),
                            new Position(0.004f, 57.358002f, 0.044f),
                            new Position(0, 180, 0));
            gadget.setGroupId(stageGroup(scene.getId()));
            gadget.setConfigId(prop.configId());
            gadget.buildContent();
            added.add(gadget);
        }
        if (!added.isEmpty()) {
            scene.addEntities(added);
            Grasscutter.getLogger()
                    .info(
                            "[RoleCombat] Spawned stage props {} in scene {}",
                            added.stream().map(EntityGadget::getGadgetId).toList(),
                            scene.getId());
        }
    }

    static List<GameEntity> stageProps(Scene scene) {
        return scene.getEntities().values().stream()
                .filter(e -> e instanceof EntityGadget g && isFixture(g))
                .toList();
    }

    private RoleCombatRoom48() {}

    public static boolean isOpen(Player player) {
        return !GAME_OPTIONS.questing.enabled || player.getOpenStates().getOrDefault(OPEN_STATE, 0) > 0;
    }

    public static boolean echoesOpen(Player player) {
        return isOpen(player)
                && player.getLevel() >= 35
                && (!GAME_OPTIONS.questing.enabled
                        || player.getOpenStates().getOrDefault(ECHOES_OPEN_STATE, 0) > 0);
    }

    // SceneNpcBornNoGroup is client-side. 7067803=3 selects Wolf (9500) instead of
    // investigation 1728. Leave 7067701 unset so the other investigation points stay visible.
    public static List<Quest> missingStory(Player player) {
        if (player.getSceneId() != SCENE || GAME_OPTIONS.questing.enabled) return List.of();
        List<Quest> result = new ArrayList<>();
        for (int id : new int[] {7067602, 7067803}) {
            var parent = player.getQuestManager().getMainQuestById(id / 100);
            var actual = parent == null ? null : parent.getChildQuestById(id);
            if (actual != null && actual.getState() != QuestState.QUEST_STATE_UNSTARTED) {
                if (actual.getState() != QuestState.QUEST_STATE_FINISHED) break;
                continue;
            }
            result.add(
                    Quest.newBuilder()
                            .setQuestId(id)
                            .setParentQuestId(id / 100)
                            .setState(QuestState.QUEST_STATE_FINISHED.getValue())
                            .build());
        }
        return result;
    }

    private record Fixture(
            int configId, int gadgetId, int point, float x, float y, float z, float yaw) {
        Position position() {
            var entry = point == 0 ? null : GameData.getScenePointEntryById(SCENE, point);
            var pos = entry == null ? null : entry.getPointData().getPos();
            return pos != null ? pos : new Position(x, y, z);
        }
    }

    // Point 4 marks the painting on the map, above a chair. Use the actual transform
    // of config 1012 from scene3_group248000001.lua instead.
    private static final List<Fixture> FIXTURES =
            List.of(
                    new Fixture(1001, BOOK, 3, 40.0622f, 1.065f, 23.6196f, 0),
                    new Fixture(1002, 70350503, 0, 43.35f, 0.24f, 22.5f, -20),
                    new Fixture(1003, 70350504, 0, 32.3f, 0.49f, 37.8f, 90),
                    new Fixture(1004, 70350505, 0, 48.96f, 0.49f, 37.8f, -90),
                    new Fixture(1012, PAINTING, 0, 48.110001f, 0.452f, 43.605999f, 302.411f));

    public static void enter(Player player) {
        int sceneId = player.getSceneId();
        if (sceneId != SCENE && !isStage(sceneId)) return;
        Scene scene = player.getScene();
        if (scene == null || scene.getId() != sceneId) return;
        if (isStage(sceneId)) {
            loadStage(player, scene);
            return;
        }
        if (!isOpen(player)) return;
        synchronized (scene) {
            // Prefer a native group if a complete scene resource pack has been installed.
            var scripts = scene.getScriptManager();
            if (scripts.isInit()
                    && Files.isRegularFile(FileUtils.getScriptPath("Scene/48000/scene48000_block48000.lua"))
                    && scripts.getGroupById(GROUP) != null) return;
            var present = new HashSet<Integer>();
            for (var entity : scene.getEntities().values()) {
                if (entity instanceof EntityGadget gadget) present.add(gadget.getGadgetId());
            }
            List<EntityGadget> added = new ArrayList<>();
            for (var fixture : FIXTURES) {
                int id = fixture.gadgetId();
                if (present.contains(id)) continue;
                if (!GameData.getGadgetDataMap().containsKey(id)) {
                    Grasscutter.getLogger().warn("[RoleCombat] Missing gadget data {}", id);
                    continue;
                }
                var gadget =
                        new EntityGadget(scene, id, fixture.position(), new Position(0, fixture.yaw(), 0));
                gadget.setGroupId(GROUP);
                gadget.setConfigId(fixture.configId());
                // Only InteractState enables extra button 1 (UI_CHAR_MASTER_TITLE).
                if (id == PAINTING && echoesOpen(player)) {
                    gadget.setState(emu.grasscutter.scripts.constants.ScriptGadgetState.GearStart);
                }
                gadget.buildContent();
                added.add(gadget);
            }
            if (!added.isEmpty()) {
                scene.addEntities(added);
                Grasscutter.getLogger()
                        .info("[RoleCombat] Spawned {} fixtures in scene {}", added.size(), SCENE);
            }
        }
    }

    public static boolean isFixture(EntityGadget gadget) {
        if (gadget.getScene() == null) return false;
        int scene = gadget.getScene().getId();
        if (isStage(scene)) return gadget.getGadgetId() == EDITOR || gadget.getGadgetId() == KEY;
        return scene == SCENE && FIXTURES.stream().anyMatch(f -> f.gadgetId() == gadget.getGadgetId());
    }

    public static final class Interaction extends GadgetContent {
        public Interaction(EntityGadget gadget) {
            super(gadget);
        }

        @Override
        public boolean onInteract(Player player, GadgetInteractReq request) {
            var gadget = getGadget();
            if (gadget.getGadgetId() == KEY
                    || player.getScene() != gadget.getScene()
                    || !isOpen(player)
                    || (gadget.getGadgetId() == PAINTING && !echoesOpen(player))
                    || (gadget.getGadgetId() == EDITOR && !hasSelectedStage(player))
                    || (request.getGadgetId() != 0 && request.getGadgetId() != gadget.getGadgetId())
                    || !(player.getPosition().computeDistance(gadget.getPosition()) <= 8)) {
                player.sendPacket(new PacketGadgetInteractRsp());
                return false;
            }
            player.sendPacket(
                    new PacketGadgetInteractRsp(
                            gadget, InteractType.INTERACT_TYPE_UI_INTERACT, request.getOpType()));
            if (gadget.getGadgetId() == PAINTING) ActivityEntryMessages48.sendEchoes(player);
            if (gadget.getGadgetId() == BOOK) ActivityEntryMessages48.sendSchedule(player);
            if (gadget.getGadgetId() == EDITOR)
                Grasscutter.getLogger()
                        .info("[RoleCombat] Team editor interaction in scene {}", player.getSceneId());
            return false; // Persistent UI props are never gathered or destroyed.
        }

        @Override
        public void onBuildProto(SceneGadgetInfo.Builder info) {
            if (getGadget().getGadgetId() == PAINTING)
                info.setIsEnableInteract(
                        getGadget().getState()
                                == emu.grasscutter.scripts.constants.ScriptGadgetState.GearStart);
            if (getGadget().getGadgetId() == KEY) info.setIsEnableInteract(false);
        }
    }
}
