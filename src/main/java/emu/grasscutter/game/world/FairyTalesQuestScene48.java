package emu.grasscutter.game.world;

import static emu.grasscutter.game.quest.FairyTalesQuest48.*;
import static emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType.VISION_TYPE_REMOVE;
import static emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType.VISION_TYPE_MEET;
import static emu.grasscutter.game.quest.enums.QuestContent.QUEST_CONTENT_COMPLETE_TALK;
import static emu.grasscutter.game.quest.enums.QuestContent.QUEST_CONTENT_FINISH_PLOT;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.entity.gadget.GadgetWorktop;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.ElementType;
import emu.grasscutter.server.event.player.PlayerTeleportEvent.TeleportType;
import emu.grasscutter.game.quest.*;
import emu.grasscutter.game.world.FairyTalesQuestRules48.Target;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.InterOpTypeOuterClass.InterOpType;
import emu.grasscutter.net.proto.InteractTypeOuterClass.InteractType;
import emu.grasscutter.net.proto.SceneEntityInfoOuterClass.SceneEntityInfo;
import emu.grasscutter.scripts.data.*;
import emu.grasscutter.server.packet.send.*;
import emu.grasscutter.utils.FileUtils;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Active-step entities only. Never insert fallback groups into script or player save data. */
public final class FairyTalesQuestScene48 {
    private static final int INVISIBLE_WORKTOP = 70950037;
    private static final int COMMON_WORKTOP = 70331145;
    private static final int GUARD = 21010101;
    private static final int RETRY_OPTION = 1085; // 重新启动
    private static final int RETRY_TICKS = 4;
    private final Scene scene;
    private final Map<GameQuest, Step> steps = new IdentityHashMap<>();
    private final AtomicBoolean updating = new AtomicBoolean();
    private final List<EntityGadget> parked = new ArrayList<>();
    private FairyTalesTrain48 docked;

    private void removeDocked() {
        if (docked != null) docked.cars.forEach(car -> scene.removeEntity(car, VISION_TYPE_REMOVE));
        docked = null;
    }
    private GameQuest requestedRide;
    private volatile boolean waitingForPost;

    // LOADED is set during EnterSceneDoneReq. At that point the 4.8 client can
    // still be preparing quest actors in PostInitLuaGlobal.
    public void beginLoading(Player player) {
        if (player == scene.getHost()) waitingForPost = true;
    }

    public void finishLoading(Player player) {
        if (player == scene.getHost() && player.getScene() == scene) waitingForPost = false;
    }

    private void removeParked() {
        parked.forEach(car -> scene.removeEntity(car, VISION_TYPE_REMOVE));
        parked.clear();
    }

    private FairyTalesQuestScene48(Scene scene) {
        this.scene = scene;
    }

    public static FairyTalesQuestScene48 forScene(Scene scene) {
        int id = scene.getId();
        return id == 3 || missingBlocks(id) ? new FairyTalesQuestScene48(scene) : null;
    }

    public static boolean missingBlocks(int id) {
        if (id == 100) {
            for (int block : new int[] {910001,910002,910003,910004,910005,910006,910007,910008,910009,910099}) {
                if (!Files.notExists(FileUtils.getScriptPath("Scene/100/scene100_block" + block + ".lua")))
                    return false;
            }
            return true;
        }
        return (id == 20220 || id == 20221 || id == 20223)
                && Files.notExists(FileUtils.getScriptPath("Scene/" + id + "/scene" + id + "_block" + id + ".lua"));
    }

    private boolean solo(Player player) {
        return !waitingForPost && player != null && scene.getHost() == player && player.getScene() == scene
                && !player.isInMultiplayer() && scene.getPlayerCount() == 1
                && scene.getPlayers().contains(player) && player.getSceneLoadState() == Player.SceneLoadState.LOADED;
    }

    private boolean missing(Target target) {
        if (target.group() == 0) return true;
        int id = scene.getId();
        return scene.getScriptManager().getGroupInstanceById(target.group()) == null
                && !Files.exists(FileUtils.getScriptPath("Scene/" + id + "/scene" + id
                        + "_group" + target.group() + ".lua"));
    }

    private static List<GameQuest> active(Player player, int sceneId) {
        var result = new ArrayList<GameQuest>();
        var manager = player.getQuestManager();
        synchronized (manager) {
            for (var main : manager.getActiveMainQuests()) {
                if (!supports(main.getParentQuestId())) continue;
                for (var quest : main.getActiveQuests()) {
                    if (sceneId != 3 || quest.getSubQuestId() == 4016202 || quest.getSubQuestId() == 4016203)
                        result.add(quest);
                }
            }
        }
        return result;
    }

    void tick() {
        if (!updating.compareAndSet(false, true)) return;
        try {
            var host = scene.getHost();
            var active = solo(host) ? active(host, scene.getId()) : List.<GameQuest>of();
            synchronized (scene) {
                if (!parked.stream().allMatch(this::present)) removeParked();
                if (docked != null && (!solo(host) || !docked.cars.stream().allMatch(this::present)
                        || host.getPosition().computeDistance(docked.getPosition()) > 60
                        || scene.getScriptManager().getGroupInstanceById(docked.getGroupId()) != null))
                    removeDocked();
                steps.entrySet().removeIf(entry -> {
                    if (active.contains(entry.getKey())) return false;
                    entry.getValue().remove();
                    return true;
                });
            }
            for (var quest : active) {
                Step step;
                synchronized (scene) {
                    if (!solo(host) || !current(quest)) continue;
                    step = steps.computeIfAbsent(quest, Step::new);
                }
                // Entity constructors allocate IDs under World. Never hold Scene during allocation.
                step.update(host);
                step.updateDialogue(host);
            }
            synchronized (scene) {
                if (!parked.isEmpty() && steps.values().stream().noneMatch(s -> s.fixtures.containsAll(parked)))
                    removeParked();
                if (!solo(host)) requestedRide = null;
            }
        } finally {
            updating.set(false);
        }
    }

    void clear() {
        synchronized (scene) {
            steps.values().forEach(Step::remove);
            steps.clear();
            waitingForPost = false;
            requestedRide = null;
            removeParked();
            removeDocked();
        }
    }

    public EntityNPC resolveNpc(Player player, int parent, int stepId, int npcId) {
        if (!solo(player) || npcId <= 0 || !supports(stepId == 0 ? parent : stepId / 100)
                || stepId != 0 && parent != 0 && parent != stepId / 100) return null;
        tick();
        synchronized (scene) {
            EntityNPC found = null;
            for (var step : steps.values()) {
                if (parent != 0 && parent != step.quest.getMainQuestId()
                        || stepId != 0 && stepId != step.quest.getSubQuestId() || !step.live(player)) continue;
                int id = npcId;
                for (var actor : step.actors) if (actor.alias == npcId) id = actor.id;
                var npc = step.npcs.get(id);
                if (npc == null) {
                    for (var e : step.fixtures)
                        if (e instanceof EntityNPC actor && actor.getConfigId() == id) npc = actor;
                }
                if (!present(npc)) continue;
                if (found != null && found != npc) return null; // ambiguous parent-only request
                found = npc;
            }
            return found;
        }
    }

    /** Some 4.8 talks report the player's entity and omit the separate speaker field. */
    public EntityNPC speaker(Player player, int talkId) {
        if (!solo(player)) return null;
        var talk = GameData.getTalkConfigDataMap().get(talkId);
        if (talk == null || talk.getNpcId() == null || !supports(talk.getQuestId())) return null;
        synchronized (scene) {
            EntityNPC nearest = null;
            double distance = 10;
            for (var step : steps.values()) {
                if (!step.live(player) || step.quest.getMainQuestId() != talk.getQuestId()
                        || step.quest.getQuestData().getFinishCond().stream().noneMatch(c ->
                                c.getType() == QUEST_CONTENT_COMPLETE_TALK && c.getParam()[0] == talkId)) continue;
                for (var npc : step.npcs.values()) {
                    if (!present(npc) || !talk.getNpcId().contains(npc.getEntityTypeId())) continue;
                    double d = npc.getPosition().computeDistance(player.getPosition());
                    if (d < distance) {
                        distance = d;
                        nearest = npc;
                    }
                }
            }
            return nearest;
        }
    }

    /** Command fallback for a client that did not show the interaction prompt. */
    public boolean retry(Player player, int stepId) {
        if (!solo(player) || !supports(stepId / 100)) return false;
        var quest = player.getQuestManager().getQuestById(stepId);
        if (!current(quest)) return false;
        synchronized (scene) {
            var step = steps.get(quest);
            return step != null && step.retryDialogue(player, null, true);
        }
    }

    private boolean present(GameEntity entity) {
        return entity != null && entity.isAlive() && scene.getEntityById(entity.getId()) == entity;
    }

    private record Actor(int id, int room, QuestPoint48 point, TeleportData.PlatformInfo platform, int alias) {
        Actor(int id, int room, QuestPoint48 point) { this(id, room, point, null, id); }

        boolean sharesSeat(Actor other) {
            var seat = other.platform;
            return platform != null && seat != null && platform.getSceneId() == seat.getSceneId()
                    && platform.getGroupId() == seat.getGroupId() && platform.getConfigId() == seat.getConfigId()
                    && platform.getOffsetPos() != null && seat.getOffsetPos() != null
                    && platform.getOffsetPos().equal3d(seat.getOffsetPos());
        }

        boolean aboard(Target stop) {
            // While returning to the platform for the plot, keep actors on land at their
            // ShareConfig marks. The next step boards them at the corresponding offsets.
            return stop != null && !stop.rule().prop && platform != null && platform.getOffsetPos() != null
                    && platform.getSceneId() == stop.visual().scene() && platform.getGroupId() == stop.group()
                    && stop.rule().carriage != 0 && platform.getConfigId() == stop.rule().carriage;
        }
    }

    private List<Actor> actors(int id) {
        var actors = new LinkedHashMap<Integer, Actor>();
        var config = GameData.getTeleportDataMap().get(id);
        if (config != null && config.getNpcs() != null) {
            for (var npc : config.getNpcs()) {
                if (npc.getScene_id() != scene.getId()) continue;
                var point = QuestPoint48.parse(scene.getId(), npc.getPos());
                if (point != null) actors.putIfAbsent(npc.getId(), new Actor(npc.getId(), npc.getRoom_id(), point, npc.getPlatformInfo(), npc.getId()));
            }
        }
        var rewind = GameData.getRewindDataMap().get(id);
        if (rewind != null && rewind.getNpcs() != null) {
            for (var npc : rewind.getNpcs()) {
                if (npc.getScene_id() != scene.getId()) continue;
                var point = QuestPoint48.parse(scene.getId(), npc.getPos());
                if (point != null) actors.putIfAbsent(npc.getId(), new Actor(npc.getId(), npc.getRoom_id(), point));
            }
        }
        // Keep the participants used by the very next dialogue, even when its own
        // quest_data is empty. Coordinates are taken from the same chapter.
        switch (id) {
            case 4016324 -> carry(actors, 4016323, 30562);
            case 4016456 -> carry(actors, 4016404, 2670);
            case 4016450 -> carry(actors, 4016417, 1005);
            case 4016438 -> carry(actors, 4016435, 30557);
            case 4016436, 4016453 -> carry(actors, 4016439, 2670);
            case 7906002 -> carry(actors, 7906001, 21448);
            case 7906301 -> {
                var born = GameData.getSceneNpcBornData().get(scene.getId());
                if (born != null && born.getBornPosList() != null) {
                    for (var entry : born.getBornPosList()) {
                        if (entry.getGroupId() != 610001020 || entry.getConfigId() != 21442
                                || entry.getPos() == null) continue;
                        var point = new QuestPoint48(scene.getId(), entry.getPos().clone(),
                                entry.getRot() == null ? new Position() : entry.getRot().clone());
                        actors.putIfAbsent(21442, new Actor(21442, 0, point));
                    }
                }
            }
            case 7906025 -> carry(actors, 7906003, 21452);
            case 7906026 -> carry(actors, 7906003, 21453);
            case 7906027 -> carry(actors, 7906003, 21454);
            case 7906010, 7906022, 7906012, 7906013, 7906015, 7906014, 7906019 -> {
                for (int npc : new int[] {21451, 21456, 21457}) carry(actors, 7906001, npc);
            }
        }
        // Some rows list both the travelling actor and the playable version at exactly the same spot.
        for (var pair : new int[][] {{2670,1054}, {2661,1069}}) {
            var a = actors.get(pair[0]);
            var b = actors.get(pair[1]);
            if (a == null || b == null || a.point.pos().computeDistance(b.point.pos()) >= 0.05) continue;
            // Client quest actors are named Npc2670 / Npc2661, including on the train.
            // Both IDs in a real pair resolve to the same actor, never two overlapping models.
            if ((a.platform != null || b.platform != null) && !a.sharesSeat(b)) continue;
            actors.put(a.id, new Actor(a.id, a.room, a.point, a.platform, b.id));
            actors.remove(b.id);
        }
        return List.copyOf(actors.values());
    }

    private void carry(Map<Integer, Actor> actors, int source, int id) {
        var config = GameData.getTeleportDataMap().get(source);
        if (config == null || config.getNpcs() == null) return;
        for (var npc : config.getNpcs()) {
            if (npc.getId() != id || npc.getScene_id() != scene.getId()) continue;
            var point = QuestPoint48.parse(scene.getId(), npc.getPos());
            if (point != null) actors.putIfAbsent(id, new Actor(id, npc.getRoom_id(), point));
        }
    }

    private int blockAt(Position pos) {
        var scripts = scene.getScriptManager();
        if (!scripts.isInit() || scripts.getBlocks() == null) return 0;
        // Use the unpadded bounds. SceneBlock.contains includes the streaming margin.
        for (var block : scripts.getBlocks().values()) {
            if (block.min != null && block.max != null
                    && pos.getX() >= block.min.getX() && pos.getX() < block.max.getX()
                    && pos.getZ() >= block.min.getZ() && pos.getZ() < block.max.getZ()) return block.id;
        }
        return 0;
    }

    private EntityNPC actor(GameQuest quest, Actor actor) {
        return actor(quest, actor, null);
    }

    private EntityNPC actor(GameQuest quest, Actor actor, EntityGadget train) {
        var npc = new SceneNPC();
        npc.group = SceneGroup.of(0);
        npc.npc_id = actor.id;
        npc.config_id = actor.id;
        npc.pos = actor.point.pos();
        npc.rot = actor.point.rot();
        if (train != null) {
            npc.pos = FairyTalesTrain48.worldPosition(train, actor.platform.getOffsetPos());
            npc.rot = train.getRotation().clone();
            if (actor.platform.getOffsetRot() != null) npc.rot.add(actor.platform.getOffsetRot());
        }
        var entity = new EntityNPC(scene, npc, blockAt(npc.pos), 0) {
            @Override public void initAbilities() {}

            @Override public Position getPosition() {
                return train == null ? super.getPosition()
                        : FairyTalesTrain48.worldPosition(train, actor.platform.getOffsetPos());
            }

            @Override public SceneEntityInfo toProto() {
                var info = super.toProto().toBuilder();
                if (train != null) info.getMotionInfoBuilder().setRefId(train.getId())
                        .setRefPos(actor.platform.getOffsetPos().toProto()).setState(getMotionState());
                info.getNpcBuilder().setParentQuestId(quest.getMainQuestId()).setRoomId(actor.room);
                if (train != null) info.getNpcBuilder().setBlockId(blockAt(getPosition()));
                return info.build();
            }
        };
        if (train != null)
            entity.setMotionState(emu.grasscutter.net.proto.MotionStateOuterClass.MotionState.MOTION_STATE_SIT_IDLE);
        return entity;
    }

    private final class Step {
        final GameQuest quest;
        final List<Actor> actors;
        final Position origin;
        final Map<Integer, EntityNPC> npcs = new HashMap<>();
        final List<GameEntity> fixtures = new ArrayList<>();
        final List<Position> dialoguePoints;
        Position nearby;
        Operator retry;
        int nearbyTicks;
        boolean announced;
        boolean boardingSyncPending;
        Target target;
        FairyTalesTrain48 ride;
        Position recovery;
        int stage;
        boolean busy, completed;

        Step(GameQuest quest) {
            this.quest = quest;
            this.actors = actors(quest.getSubQuestId());
            this.dialoguePoints = dialoguePoints();
            this.origin = quest.getOwner().getPosition().clone();
            this.recovery = origin;
        }

        // A guide is usually the player's mark, not the NPC's feet. Some steps
        // have only a talk and a placement, or a separate client plot trigger.
        private List<Position> dialoguePoints() {
            var row = quest.getQuestData();
            if (!"QUEST_SHOW".equals(row.getShowType()) || row.getFinishCond().size() != 1) return List.of();
            var condition = row.getFinishCond().get(0);
            if (condition.getType() != QUEST_CONTENT_COMPLETE_TALK
                    && condition.getType() != QUEST_CONTENT_FINISH_PLOT) return List.of();
            var points = new ArrayList<Position>();
            var guide = FairyTalesQuestRules48.guide(quest.getSubQuestId());
            if (guide != null && guide.scene() == scene.getId()) points.add(guide.pos());
            if (scene.getId() == 100 && quest.getSubQuestId() == 4016322) {
                // Q40163ClientConfig._Q4016322TriggerPoint_ is the hook, not the map marker.
                var hook = FairyTalesQuestRules48.guide(4016320);
                if (hook != null && hook.scene() == scene.getId()) points.add(hook.pos());
            }
            if (points.isEmpty() && condition.getType() == QUEST_CONTENT_COMPLETE_TALK) {
                var talk = GameData.getTalkConfigDataMap().get(condition.getParam()[0]);
                for (var actor : actors) {
                    if (actor.platform != null || talk != null && talk.getNpcId() != null
                            && !talk.getNpcId().contains(actor.id) && !talk.getNpcId().contains(actor.alias)) continue;
                    points.add(actor.point.pos());
                    break;
                }
            }
            return List.copyOf(points);
        }

        private void clearRetry() {
            if (retry != null) scene.removeEntity(retry, VISION_TYPE_REMOVE);
            retry = null;
            nearbyTicks = 0;
        }

        private void leaveDialogue() {
            clearRetry();
            nearby = null;
            if (announced && quest.getOwner().getScene() == scene)
                quest.getOwner().sendPacket(new PacketServerCondMeetQuestListUpdateNotify(quest.getSubQuestId(), false));
            announced = false;
        }

        private void announce(Player player, String reason) {
            // No quest start/finish, events or scripts here. Keep the actual times, progress
            // and parent record intact, including for a resumed or replayed chapter.
            int id = quest.getSubQuestId();
            if (announced) player.sendPacket(new PacketServerCondMeetQuestListUpdateNotify(id, false));
            player.sendPacket(new PacketFinishedParentQuestUpdateNotify(quest.getMainQuest()));
            player.sendPacket(new PacketServerCondMeetQuestListUpdateNotify(id, true));
            announced = true;
            player.sendPacket(new PacketQuestListUpdateNotify(quest));
            player.sendPacket(new PacketQuestProgressUpdateNotify(quest));
            var visible = new ArrayList<GameEntity>();
            if (ride == null) visible.addAll(npcs.values());
            for (var entity : fixtures) if (entity instanceof EntityNPC) visible.add(entity);
            visible.removeIf(npc -> !present(npc));
            if (!visible.isEmpty()) {
                // Explicit retry also discards stale client models. Keep the server IDs and
                // platform intact so in-flight NPC requests and movement remain valid.
                if (reason.equals("retry"))
                    player.sendPacket(new PacketSceneEntityDisappearNotify(visible, VISION_TYPE_REMOVE));
                player.sendPacket(new PacketSceneEntityAppearNotify(visible, VISION_TYPE_MEET));
            }
            Grasscutter.getLogger().info("[FairyQuest] sync={} step={} scene={} actors={}", reason, id,
                    scene.getId(), visible.stream().map(GameEntity::getEntityTypeId).sorted().toList());
        }

        void updateDialogue(Player player) {
            if (dialoguePoints.isEmpty() || scene.isPaused()) return;
            Position point;
            synchronized (scene) {
                if (!live(player) || busy || completed) return;
                point = null;
                if (target == null || missing(target)) {
                    for (var candidate : dialoguePoints) {
                        if (player.getPosition().computeDistance(candidate) <= (nearby == candidate ? 10 : 6)) {
                            point = candidate;
                            break;
                        }
                    }
                }
                if (nearby != point) {
                    leaveDialogue();
                    nearby = point;
                    if (point != null) announce(player, "approach");
                }
                if (point == null || present(retry) || ++nearbyTicks < RETRY_TICKS
                        || !usableWorktop(INVISIBLE_WORKTOP)) return;
            }
            // World allocates entity IDs. Never enter World while holding the scene lock.
            var created = new Operator(this, point.clone());
            synchronized (scene) {
                if (!live(player) || point != nearby || present(retry) || nearbyTicks < RETRY_TICKS) return;
                retry = created;
                scene.addEntity(created);
            }
        }

        boolean retryDialogue(Player player, Operator source, boolean select) {
            synchronized (scene) {
                if (!live(player) || busy || completed
                        || !present(player.getTeamManager().getCurrentAvatarEntity())
                        || target != null && !missing(target)) return false;
                if (source != null && (source != retry || !present(source))) return false;
                if (ride != null) {
                    if (source != null || !present(ride)
                            || !(player.getPosition().computeDistance(ride.getPosition()) <= 25)) return false;
                } else if (nearby == null || !(player.getPosition().computeDistance(nearby) <= 5)) {
                    return false;
                }
                if (select) {
                    clearRetry();
                    announce(player, "retry");
                }
                return true;
            }
        }

        void remove() {
            leaveDialogue();
            npcs.values().forEach(npc -> scene.removeEntity(npc, VISION_TYPE_REMOVE));
            npcs.clear();
            clearFixtures();
        }

        void clearFixtures() {
            for (var entity : fixtures)
                if (!parked.contains(entity) && (docked == null || !docked.cars.contains(entity)))
                    scene.removeEntity(entity, VISION_TYPE_REMOVE);
            fixtures.clear();
            ride = null;
        }

        boolean live(Player player) {
            return solo(player) && player == quest.getOwner() && steps.get(quest) == this && current(quest);
        }

        boolean duplicate(Actor actor) {
            return scene.getEntities().values().stream().anyMatch(e -> e instanceof EntityNPC
                    && e.getEntityTypeId() == actor.id && e.getPosition().computeDistance(actor.point.pos()) < 5);
        }

        void update(Player player) {
            if (updateRide(player)) return;
            var next = FairyTalesQuestRules48.resolve(quest.getQuestData(), scene.getId(),
                    quest.getSubQuestId() == 7907802 ? origin : player.getPosition());
            for (var actor : actors) {
                if (actor.aboard(next) || !GameData.getNpcDataMap().containsKey(actor.id)) continue;
                synchronized (scene) {
                    var old = npcs.get(actor.id);
                    if (!(player.getPosition().computeDistance(actor.point.pos()) <= (old == null ? 85 : 105))) {
                        if (old != null) scene.removeEntity(npcs.remove(actor.id), VISION_TYPE_REMOVE);
                        continue;
                    }
                    if (present(old) || duplicate(actor)) continue;
                }
                var npc = actor(quest, actor);
                synchronized (scene) {
                    if (!live(player)) return;
                    if (!duplicate(actor)) {
                        npcs.put(actor.id, npc);
                        scene.addEntity(npc);
                    }
                }
            }

            if (next == null) return;
            int phase;
            Position reboard;
            synchronized (scene) {
                if (!live(player) || busy || completed) return;
                // On arrival the actual platform remains under the player. Only a fresh
                // scene load needs the static stop prop for the following dialogue.
                if (next.rule().prop && present(docked) && docked.getGroupId() == next.group()
                        && next.visual().pos().computeDistance(docked.getPosition()) < 2) return;
                reboard = null;
                if (next.rule().rideSeconds > 0 && recovery != null) {
                    if (FairyTalesTrain48.onRoute(next, recovery)
                            && player.getPosition().computeDistance(recovery) <= 15
                            && usableWorktop(INVISIBLE_WORKTOP)) {
                        reboard = recovery;
                    } else {
                        recovery = null;
                        clearFixtures();
                    }
                }
                if ((reboard == null && !(player.getPosition().computeDistance(next.pos()) <= (fixtures.isEmpty() ? 90 : 115)))
                        || !missing(next) || occupied(next)) {
                    clearFixtures();
                    return;
                }
                if (!fixtures.isEmpty() && fixtures.stream().allMatch(FairyTalesQuestScene48.this::present))
                    return;
                clearFixtures();
                phase = stage;
            }
            var created = reboard == null ? create(next, phase)
                    : List.<GameEntity>of(new Operator(this, next, INVISIBLE_WORKTOP, reboard, true, next.rule().option));
            Operator boarding = null;
            synchronized (scene) {
                if (created.isEmpty() || !live(player) || busy || completed || stage != phase
                        || !fixtures.isEmpty() || !missing(next) || occupied(next)) return;
                target = next;
                // The parked body survives the intermediate plot and changes of operator.
                var added = new ArrayList<GameEntity>();
                for (var entity : created) {
                    if (next.rule().parked && entity instanceof EntityGadget g
                            && (g.getGadgetId() == next.rule().model || g.getGadgetId() == next.rule().rearModel)) {
                        if (parked.contains(g)) {
                            fixtures.add(g);
                            continue;
                        }
                        parked.add(g);
                    }
                    fixtures.add(entity);
                    added.add(entity);
                }
                if (next.rule().carriage != 0) {
                    // A passenger's motion refers to a platform that must already exist on the client.
                    scene.addEntities(added.stream().filter(e -> !(e instanceof EntityNPC)).toList());
                    scene.addEntities(added.stream().filter(EntityNPC.class::isInstance).toList());
                } else {
                    scene.addEntities(added);
                }
                if (requestedRide == quest) {
                    requestedRide = null;
                    for (var e : fixtures) {
                        if (e instanceof Operator op && player.getPosition().computeDistance(op.getPosition()) <= 5) {
                            boarding = op;
                            break;
                        }
                    }
                }
                Grasscutter.getLogger().info("[FairyQuest] step={} phase={} scene={} entities={}",
                        quest.getSubQuestId(), phase, scene.getId(), fixtures.stream().map(e ->
                                (e instanceof EntityGadget g ? g.getGadgetId() : e.getEntityTypeId())
                                        + "@" + e.getPosition()).toList());
            }
            if (boarding != null) advance(player, boarding);
        }

        boolean occupied(Target next) {
            if (next.group() == 0) return false;
            return scene.getEntities().values().stream().anyMatch(e ->
                    e.getGroupId() == next.group() && !parked.contains(e) && !fixtures.contains(e)
                    && (e.getConfigId() == next.config() || next.rule().carriage != 0
                            && (e.getConfigId() == next.rule().carriage
                                    || e.getConfigId() == next.rule().carriage + 1)));
        }

        List<GameEntity> create(Target next, int phase) {
            var rule = next.rule();
            var pos = next.pos().clone();
            if (rule.item != 0) {
                var data = GameData.getItemDataMap().get(rule.item);
                if (data == null || quest.getOwner().getInventory().getItemCountById(rule.item) > 0)
                    return List.of();
                return List.of(new Material(this, data, pos.addY(0.25f)));
            }
            if (rule.battle && phase == 0) {
                var monster = GameData.getMonsterDataMap().get(GUARD);
                if (monster == null) return List.of();
                var guard = new EntityMonster(scene, monster, pos.addX(2), new Position(),
                        scene.getLevelForMonster(GUARD, 20)) {
                    @Override public void onDeath(int killerId) {
                        super.onDeath(killerId);
                        synchronized (scene) {
                            if (fixtures.contains(this) && live(quest.getOwner())) stage = 1;
                        }
                    }
                };
                return List.of(guard);
            }
            var result = new ArrayList<GameEntity>();
            // Keep each stage's interaction on the actual visible object. The
            // train is special: its guide can point to a separate boarding spot.
            var visual = next.visual().pos().clone();
            if (rule.puzzle && phase > 0) {
                float dx = phase == 1 ? 3 : -3;
                pos.addX(dx).addZ(2);
                visual.addX(dx).addZ(2);
            }
            var action = rule.actions.isEmpty() ? null : rule.actions.get(phase);
            int modelId = action == null ? rule.model : action.model;
            int option = action == null ? rule.option : action.option;
            int device = action == null ? rule.device : action.device;
            if (action != null) {
                pos.addX(action.dx).addZ(action.dz);
                visual.addX(action.dx).addZ(action.dz);
            }
            boolean hasModel = modelId != 0 && available(modelId);
            if (hasModel) {
                List<EntityGadget> models;
                synchronized (scene) {
                    models = rule.parked ? List.copyOf(parked) : List.of();
                }
                if (models.isEmpty()) {
                    var model = new Prop(this, modelId, visual, next.visual().rot(), action != null && action.hit);
                    if (rule.carriage != 0 || rule.prop) {
                        model.setGroupId(next.group());
                        model.setConfigId(rule.carriage != 0 ? rule.carriage : next.config());
                    }
                    models = rule.carriage != 0 ? FairyTalesTrain48.assemble(model, next) : List.of(model);
                }
                result.addAll(models);
                if (rule.carriage != 0) addPassengers(result, next, models.get(0));
            }
            if (rule.posts) {
                for (int i = 0; i < rule.actions.size(); i++) {
                    if (i == phase) continue;
                    var post = rule.actions.get(i);
                    if (!available(post.model)) continue;
                    var point = next.visual().pos().clone().addX(post.dx).addZ(post.dz);
                    var pillar = new Prop(this, post.model, point, next.visual().rot(), false);
                    if (i < phase) pillar.setState(201);
                    result.add(pillar);
                }
            }
            if (rule.prop) return result;
            if (rule.conductor != 0 && GameData.getNpcDataMap().containsKey(rule.conductor)) {
                var point = new QuestPoint48(scene.getId(), pos.clone(), new Position(0, 173, 0));
                result.add(actor(quest, new Actor(rule.conductor, 0, point)));
            }
            if (device > 0 && available(device))
                result.add(new Device(this, device, pos, next.visual().rot()));
            int worktop = rule.operator != 0 ? rule.operator : hasModel ? INVISIBLE_WORKTOP : COMMON_WORKTOP;
            if (!usableWorktop(worktop)) worktop = COMMON_WORKTOP;
            if (!usableWorktop(worktop)) return List.of();
            result.add(new Operator(this, next, worktop, pos, false, option));
            if (next.platform() != null && usableWorktop(INVISIBLE_WORKTOP))
                result.add(new Operator(this, next, INVISIBLE_WORKTOP, next.platform().clone(), true, option));
            return result;
        }

        boolean begin(Player player, GameEntity entity) {
            if (busy || completed || !live(player) || !present(entity) || !fixtures.contains(entity)
                    || !(player.getPosition().computeDistance(entity.getPosition()) <= 5)
                    || !missing(target) || occupied(target)) return false;
            var avatar = player.getTeamManager().getCurrentAvatarEntity();
            if (!present(avatar)) return false;
            busy = true;
            return true;
        }

        boolean advance(Player player, EntityGadget device) {
            Target action;
            synchronized (scene) {
                if (!begin(player, device)) return false;
                action = target;
                if (stage + 1 < action.rule().actions.size()
                        || (action.rule().puzzle || action.rule().clock) && stage < 2) {
                    stage++;
                    busy = false;
                    clearFixtures();
                    return true;
                }
            }
            boolean success = false;
            try {
                if (action.rule().rideSeconds > 0)
                    return available(action.rule().movingModel) && board(player, action);
                var dest = action.destination();
                if (dest != null && !player.getWorld().transferPlayerToScene(player, dest.scene(), dest.pos()))
                    return false;
                if (action.rule().giving != 0 && !give(quest, action.rule().giving)) return false;
                if (action.rule().depart != 0) {
                    synchronized (scene) {
                        requestedRide = quest.getMainQuest().getChildQuestById(action.rule().depart);
                    }
                }
                if (action.key() != null) notifyLua(quest, action.key());
                success = true;
                Grasscutter.getLogger().info("[FairyQuest] interaction step={} key={} destination={}",
                        quest.getSubQuestId(), action.key(), dest == null ? null : dest.scene());
                return true;
            } finally {
                synchronized (scene) {
                    busy = false;
                    if (success) {
                        completed = true;
                        clearFixtures();
                    }
                }
            }
        }

        private void addPassengers(List<GameEntity> entities, Target stop, EntityGadget train) {
            for (var rider : actors) {
                if (rider.aboard(stop) && GameData.getNpcDataMap().containsKey(rider.id))
                    entities.add(actor(quest, rider, train));
            }
        }

        private boolean board(Player player, Target stop) {
            var end = QuestPoint48.parse(scene.getId(), stop.rule().railEnd);
            if (end == null || stop.rule().seat == null || stop.destination() == null) return false;
            var train = new FairyTalesTrain48(scene, stop, end);
            var passengers = new ArrayList<GameEntity>();
            addPassengers(passengers, stop, train);
            synchronized (scene) {
                if (!live(player) || !missing(stop) || occupied(stop)) return false;
                clearFixtures();
                removeParked();
                removeDocked();
                recovery = null;
                ride = train;
                fixtures.addAll(train.cars);
                train.depart();
                scene.addEntities(train.cars);
            }
            // Use the same-scene reposition path. A scene reload would destroy the ride.
            boolean boarded = false;
            try {
                boarded = player.getWorld().transferPlayerToScene(
                        player, scene.getId(), TeleportType.COMMAND, null, train.seat.clone());
                if (boarded) synchronized (scene) {
                    if (ride != train || !live(player)) return false;
                    train.syncAvatar(player, false);
                    fixtures.addAll(passengers);
                    scene.addEntities(passengers);
                    boardingSyncPending = !passengers.isEmpty();
                    Grasscutter.getLogger().info("[FairyQuest] train departed step={} seconds={} cars={} seated={}",
                            quest.getSubQuestId(), stop.rule().rideSeconds,
                            train.cars.stream().map(EntityGadget::getGadgetId).toList(),
                            passengers.stream().map(GameEntity::getEntityTypeId).toList());
                }
                return boarded;
            } finally {
                if (!boarded) synchronized (scene) {
                    if (ride == train) {
                        recovery = player.getPosition().clone();
                        clearFixtures();
                    }
                }
            }
        }

        private boolean updateRide(Player player) {
            synchronized (scene) {
                if (ride == null) return false;
                if (busy) return true;
                if (scene.isPaused()) {
                    ride.resetClock();
                    return true;
                }
                if (!live(player) || !missing(target) || occupied(target)
                        || !ride.cars.stream().allMatch(FairyTalesQuestScene48.this::present)
                        || !present(player.getTeamManager().getCurrentAvatarEntity())) {
                    clearFixtures();
                    return true;
                }
                // Station actors outside the train should leave the player's view as usual.
                npcs.values().removeIf(npc -> {
                    if (player.getPosition().computeDistance(npc.getPosition()) <= 105) return false;
                    scene.removeEntity(npc, VISION_TYPE_REMOVE);
                    return true;
                });
                // A late destroy from the platform handoff must not leave a ghost seat:
                // subsequent motion updates alone cannot recreate a removed NPC.
                for (var fixture : fixtures) {
                    if (fixture instanceof EntityNPC npc && npc.isAlive() && scene.getEntityById(npc.getId()) == null)
                        scene.addEntity(npc);
                }
                var status = ride.update(player, fixtures);
                if (status == FairyTalesTrain48.Status.MOVING) {
                    if (boardingSyncPending && ride.inMotion()) {
                        boardingSyncPending = false;
                        announce(player, "aboard");
                    }
                    return true;
                }
                if (status == FairyTalesTrain48.Status.CANCELLED) {
                    clearFixtures();
                    return true;
                }
                docked = ride;
                completed = true;
                Grasscutter.getLogger().info("[FairyQuest] train step={} status=ARRIVED car={} rider={}",
                        quest.getSubQuestId(), ride.getPosition(), player.getPosition());
                clearFixtures();
            }
            // Completing the Lua objective unlocks the station dialogue. No scene
            // transfer, loading screen or forced dismount is needed here.
            notifyLua(quest, target.key());
            return true;
        }
    }

    private static boolean usableWorktop(int id) {
        var data = GameData.getGadgetDataMap().get(id);
        return data != null && data.getJsonName() != null && data.isInteractive()
                && data.getType() == emu.grasscutter.game.props.EntityType.Worktop;
    }

    private static boolean available(int id) {
        var data = GameData.getGadgetDataMap().get(id);
        return data != null && data.getJsonName() != null;
    }

    /** These entities must not go through the unrestricted generic gadget path. */
    public interface Interaction {}

    private final class Prop extends EntityGadget {
        private final Step step;
        private final boolean hit;

        Prop(Step step, int model, Position pos, Position rot, boolean hit) {
            super(FairyTalesQuestScene48.this.scene, model, pos, rot);
            this.step = step;
            this.hit = hit;
            setLockHP(true);
        }

        @Override public boolean isInteractEnabled() { return false; }

        @Override public void damage(float amount, int attacker, ElementType type) {
            if (!hit || !(amount > 0)) return;
            var player = step.quest.getOwner();
            var avatar = player.getTeamManager().getCurrentAvatarEntity();
            if (avatar != null && attacker == avatar.getId()) step.advance(player, this);
        }
    }

    /** The client may report a gadget action or use the colocated worktop. */
    private final class Device extends EntityGadget implements Interaction {
        private final Step step;

        Device(Step step, int model, Position pos, Position rot) {
            super(FairyTalesQuestScene48.this.scene, model, pos, rot);
            this.step = step;
            setLockHP(true);
        }

        @Override public void onInteract(Player player, GadgetInteractReq req) {
            boolean accepted = false;
            if (valid(this, req)) {
                if (req.getOpType() == InterOpType.INTER_OP_TYPE_FINISH) {
                    accepted = step.advance(player, this);
                } else synchronized (scene) {
                    accepted = step.begin(player, this);
                    if (accepted) step.busy = false;
                }
            }
            if (!accepted) {
                player.sendPacket(new PacketGadgetInteractRsp());
                return;
            }
            player.sendPacket(new PacketGadgetInteractRsp(this, InteractType.INTERACT_TYPE_NONE, req.getOpType()));
        }

        @Override public int onClientExecuteRequest(int p1, int p2, int p3) {
            return step.advance(step.quest.getOwner(), this) ? 0 : 1;
        }
    }

    public final class Operator extends EntityGadget implements Interaction {
        private final Step step;
        private final int optionId;
        private final boolean dialogue;

        private Operator(Step step, Position position) {
            this(step, null, INVISIBLE_WORKTOP, position, true, RETRY_OPTION);
        }

        private Operator(Step step, Target action, int worktop, Position position, boolean platform, int option) {
            super(FairyTalesQuestScene48.this.scene, worktop, position, new Position());
            this.step = step;
            this.optionId = option;
            this.dialogue = action == null;
            if (!platform) {
                setGroupId(action.group());
                setConfigId(action.config());
            }
            setLockHP(true);
            buildContent();
            ((GadgetWorktop) getContent()).addWorktopOptions(new int[] {optionId});
        }

        @Override public void onInteract(Player player, GadgetInteractReq req) {
            synchronized (scene) {
                if (!isInteractEnabled() || !valid(this, req)
                        || !(dialogue ? step.retryDialogue(player, this, false) : step.begin(player, this))) {
                    player.sendPacket(new PacketGadgetInteractRsp());
                    return;
                }
                step.busy = false;
                player.sendPacket(new PacketGadgetInteractRsp(this, InteractType.INTERACT_TYPE_NONE, req.getOpType()));
            }
        }

        public boolean select(Player player, int option) {
            return option == optionId && isInteractEnabled()
                    && (dialogue ? step.retryDialogue(player, this, true) : step.advance(player, this));
        }
    }

    private static boolean valid(EntityBaseGadget entity, GadgetInteractReq req) {
        return req.getGadgetEntityId() == entity.getId() && req.getOpType() != InterOpType.UNRECOGNIZED
                && (req.getGadgetId() == 0 || req.getGadgetId() == entity.getGadgetId());
    }

    private final class Material extends EntityItem implements Interaction {
        final Step step;

        Material(Step step, emu.grasscutter.data.excels.ItemData item, Position pos) {
            super(FairyTalesQuestScene48.this.scene, step.quest.getOwner(), item, pos, 1, false);
            this.step = step;
        }

        @Override public void onInteract(Player player, GadgetInteractReq req) {
            synchronized (scene) {
                if (!valid(this, req) || player.getInventory().getItemCountById(getItemData().getId()) > 0
                        || !step.begin(player, this)) {
                    player.sendPacket(new PacketGadgetInteractRsp());
                    return;
                }
            }
            try {
                super.onInteract(player, req);
            } finally {
                synchronized (scene) {
                    step.busy = false;
                    step.completed = player.getInventory().getItemCountById(getItemData().getId()) > 0;
                }
            }
        }
    }
}
