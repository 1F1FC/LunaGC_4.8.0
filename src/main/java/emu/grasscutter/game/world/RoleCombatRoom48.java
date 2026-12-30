package emu.grasscutter.game.world;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.entity.gadget.GadgetContent;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.quest.enums.QuestState;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.InteractTypeOuterClass.InteractType;
import emu.grasscutter.net.proto.QuestOuterClass.Quest;
import emu.grasscutter.net.proto.SceneGadgetInfoOuterClass.SceneGadgetInfo;
import emu.grasscutter.net.proto48.ActivityEntryMessages48;
import emu.grasscutter.server.packet.send.PacketGadgetInteractRsp;
import emu.grasscutter.utils.FileUtils;
import java.nio.file.Files;
import java.util.*;

/** Scene 48000 has a spawn point but no block script in the bundled resources. */
public final class RoleCombatRoom48 {
    public static final int SCENE = 48000;
    public static final int OPEN_STATE = 4700;
    private static final int GROUP = 248000001;
    private static final int BOOK = 70350506;

    private RoleCombatRoom48() {}

    public static boolean isOpen(Player player) {
        return !GAME_OPTIONS.questing.enabled || player.getOpenStates().getOrDefault(OPEN_STATE, 0) > 0;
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

    // Book and painting follow the client's map markers. The chest indicator is mapInstId 1002.
    // The missing Lua has no transform data for the three side props. Keep them on the room floor,
    // away from the spawn, the exit and the client-side NPCs.
    private static final List<Fixture> FIXTURES =
            List.of(
                    new Fixture(1001, BOOK, 3, 40.0622f, 1.065f, 23.6196f, 0),
                    new Fixture(1002, 70350503, 0, 43.35f, 0.24f, 22.5f, -20),
                    new Fixture(1003, 70350504, 0, 32.3f, 0.49f, 37.8f, 90),
                    new Fixture(1004, 70350505, 0, 48.96f, 0.49f, 37.8f, -90),
                    new Fixture(1005, 70291287, 4, 47.2103f, 1.29f, 44.2785f, -110));

    public static void enter(Player player) {
        if (player.getSceneId() != SCENE || !isOpen(player)) return;
        Scene scene = player.getScene();
        if (scene == null || scene.getId() != SCENE) return;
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
        return gadget.getScene() != null
                && gadget.getScene().getId() == SCENE
                && FIXTURES.stream().anyMatch(f -> f.gadgetId() == gadget.getGadgetId());
    }

    public static final class Interaction extends GadgetContent {
        public Interaction(EntityGadget gadget) {
            super(gadget);
        }

        @Override
        public boolean onInteract(Player player, GadgetInteractReq request) {
            var gadget = getGadget();
            if (player.getScene() != gadget.getScene()
                    || !isOpen(player)
                    || (request.getGadgetId() != 0 && request.getGadgetId() != gadget.getGadgetId())
                    || !(player.getPosition().computeDistance(gadget.getPosition()) <= 8)) {
                player.sendPacket(new PacketGadgetInteractRsp());
                return false;
            }
            player.sendPacket(
                    new PacketGadgetInteractRsp(
                            gadget, InteractType.INTERACT_TYPE_UI_INTERACT, request.getOpType()));
            if (gadget.getGadgetId() == BOOK) ActivityEntryMessages48.sendSchedule(player);
            return false; // Persistent UI props are never gathered or destroyed.
        }

        @Override
        public void onBuildProto(SceneGadgetInfo.Builder info) {}
    }
}
