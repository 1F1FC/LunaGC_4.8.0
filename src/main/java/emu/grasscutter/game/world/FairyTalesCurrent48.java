package emu.grasscutter.game.world;

import emu.grasscutter.GameConstants;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.entity.EntityAvatar;
import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.entity.GameEntity;
import emu.grasscutter.game.entity.gadget.GadgetWorktop;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.EntityType;
import emu.grasscutter.net.proto.AbilityControlBlockOuterClass.AbilityControlBlock;
import emu.grasscutter.net.proto.AbilityEmbryoOuterClass.AbilityEmbryo;
import emu.grasscutter.net.proto.AbilityInvokeArgumentOuterClass.AbilityInvokeArgument;
import emu.grasscutter.net.proto.AbilityInvokeEntryOuterClass.AbilityInvokeEntry;
import emu.grasscutter.net.proto.AbilityMetaModifierChangeOuterClass.AbilityMetaModifierChange;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.InteractTypeOuterClass.InteractType;
import emu.grasscutter.net.proto.ModifierActionOuterClass.ModifierAction;
import emu.grasscutter.net.proto.MotionStateOuterClass.MotionState;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.net.proto48.ActivityDetails48.CurrentLevel;
import emu.grasscutter.net.proto48.ActivityEntryMessages48;
import emu.grasscutter.server.packet.send.PacketAbilityChangeNotify;
import emu.grasscutter.server.packet.send.PacketActivityInfoNotify;
import emu.grasscutter.server.packet.send.PacketGadgetInteractRsp;
import emu.grasscutter.server.packet.send.PacketServerGlobalValueChangeNotify;
import emu.grasscutter.utils.FileUtils;
import emu.grasscutter.utils.Utils;
import java.nio.file.Files;
import java.util.List;

/**
 * Single-player fallback for the three missing Boreal Flurry groups in scene 100. Scene membership,
 * entrances and transitions are guarded by the scene monitor. Only the active avatar reads the
 * volatile run when rebuilding its ability list.
 */
public final class FairyTalesCurrent48 {
    private static final int GATE = 70331522;
    // Invisible operator with the "Start Challenge" option. Target config IDs start at 90000.
    private static final int CONTROL = 70360001, START_OPTION = 990, CONTROL_CONFIG = 89999;
    private static final String SHOOT = "ActivityAbility_OceanCurrent_Shoot_V4_8_Air";
    private static final int[] SKILLS = {
        Utils.abilityHash(SHOOT),
        Utils.abilityHash(SHOOT + "_ShootBullet01"),
        Utils.abilityHash(SHOOT + "_ShootBullet02")
    };
    private static final String AIR_CURRENT = "SGV_ActivityAirCurrent";
    private static final String GATE_ABILITY = "SceneObj_Air_OceanCurrent_Entrance";
    private static final int GATE_HASH = Utils.abilityHash(GATE_ABILITY);
    // AbilityMixin (2), zero-based mixin number 2, after the two visual effects.
    private static final int BUTTON = 2 | (2 << 3);
    private static final int ENTER_ACTION = 6;
    // Ordinal modifier keys: Avatar_PreShootStateCheck, Avatar_ResetGV, Avatar_Sign, Eff, Eff201.
    private static final int AVATAR_SIGN = 2;
    private final Scene scene;
    private Entrance entrance;
    private volatile Run run;

    private record Spawn(Player player, CurrentLevel level, Position position, Entrance previous) {}

    private static final class Run {
        final Player owner;
        final EntityAvatar avatar;
        final Entrance gate;
        final CurrentLevel level;
        final int schedule;
        final int teamId;
        final BorealFlurryTargets48 targets;
        int ticks;
        int outsideCurrent;
        boolean entered;

        Run(Player owner, EntityAvatar avatar, Entrance gate) {
            this.owner = owner;
            this.avatar = avatar;
            this.gate = gate;
            this.level = gate.level;
            this.schedule = owner.getActivityManager().getCurrentScheduleId();
            this.teamId = owner.getTeamManager().getEntity().getId();
            this.targets = new BorealFlurryTargets48(owner.getScene(), level, owner);
        }

        // Scene ticks once per second. Count only unpaused ticks, independently of the world clock.
        int stopReason() {
            if (!avatar.isAlive()) return 8;
            if (owner.getTeamManager().getCurrentAvatarEntity() != avatar
                    || owner.getScene().getEntities().get(avatar.getId()) != avatar) return 4;
            if (level.atEnd(owner.getPosition())) return 9;
            if (++ticks >= 240) return 1;
            if (avatar.getMotionState() == MotionState.MOTION_STATE_OCEAN_CURRENT) {
                if (!entered)
                    Grasscutter.getLogger()
                            .info(
                                    "[BorealFlurry] entered gallery={} route={}", level.galleryId(), level.routeId());
                entered = true;
                outsideCurrent = 0;
            } else if (entered) {
                // Ignore transient movement changes within the route.
                if (++outsideCurrent >= 3) return 2;
            } else if (ticks >= 12) {
                // No ocean-current movement arrived. Release all gates even if the player moved away.
                return 6;
            }
            return 0;
        }
    }

    FairyTalesCurrent48(Scene scene) {
        this.scene = scene;
    }

    public final class Entrance extends EntityGadget {
        private final CurrentLevel level;
        private final StartControl control;
        private int traceCount;

        private Entrance(CurrentLevel level, Position position) {
            super(FairyTalesCurrent48.this.scene, GATE, position);
            this.level = level;
            setGroupId(level.groupId());
            setConfigId(level.configId());
            setLockHP(true);
            var data = GameData.getGadgetDataMap().get(CONTROL);
            control = data != null && data.getType() == EntityType.Worktop && data.isInteractive()
                    ? new StartControl(this) : null;
        }

        // Keep the original model and effects. Only expose its widget if the worktop is unavailable.
        @Override
        public boolean isInteractEnabled() {
            return control == null && super.isInteractEnabled();
        }

        private List<GameEntity> parts() {
            return control == null ? List.of(this) : List.of(this, control);
        }

        private boolean present() {
            return isAlive() && getScene().getEntities().get(getId()) == this
                    && (control == null || (control.isAlive()
                            && getScene().getEntities().get(control.getId()) == control));
        }

        private boolean enabled() {
            return super.isInteractEnabled() && (control == null || control.isInteractEnabled());
        }

        private EntityGadget requestedPart(GadgetInteractReq request) {
            int id = request.getGadgetEntityId();
            EntityGadget part = id == getId() ? this : control;
            if (part == null || id != part.getId()) return null;
            int gadget = request.getGadgetId();
            return gadget == 0 || gadget == part.getGadgetId() ? part : null;
        }

        @Override
        public void onInteract(Player player, GadgetInteractReq request) {
            start(player, this, request, "interact");
        }
    }

    /** A native worktop selection reaches the server even when the local widget emits no sign. */
    public final class StartControl extends EntityGadget {
        private final Entrance gate;

        private StartControl(Entrance gate) {
            super(gate.getScene(), CONTROL, gate.getPosition());
            this.gate = gate;
            setGroupId(gate.getGroupId());
            setConfigId(CONTROL_CONFIG);
            setLockHP(true);
            buildContent();
            ((GadgetWorktop) getContent()).addWorktopOptions(new int[] {START_OPTION});
        }

        public void select(Player player, int option) {
            if (option == START_OPTION) start(player, gate, null, "worktop");
        }

        @Override
        public void onInteract(Player player, GadgetInteractReq request) {
            start(player, gate, request, "worktop-interact");
        }
    }

    private List<CurrentLevel> levels(Player player) {
        if (scene.getId() != 100
                || player == null
                || player.getScene() != scene
                || scene.getHost() != player
                || scene.getPlayerCount() != 1
                || !scene.getPlayers().contains(player)
                || player.isInMultiplayer()
                || player.getSceneLoadState() != Player.SceneLoadState.LOADED
                || player.getActivityManager() == null) return List.of();
        return player.getActivityManager().getOpenCurrentLevels();
    }

    private boolean missing(CurrentLevel level) {
        return scene.getScriptManager().getGroupInstanceById(level.groupId()) == null
                && !Files.exists(
                        FileUtils.getScriptPath("Scene/100/scene100_group" + level.groupId() + ".lua"))
                && scene.getEntities().values().stream()
                        .noneMatch(
                                entity ->
                                        entity != entrance
                                                && entity.getGroupId() == level.groupId()
                                                && entity.getConfigId() == level.configId());
    }

    private void removeEntrance() {
        var gate = entrance;
        entrance = null;
        if (gate != null) {
            var live = gate.parts().stream()
                    .filter(part -> scene.getEntities().get(part.getId()) == part)
                    .toList();
            scene.removeEntities(live, VisionType.VISION_TYPE_REMOVE);
        }
    }

    private static boolean grounded(EntityAvatar avatar) {
        if (avatar == null || avatar.getMotionState() == null) return false;
        return switch (avatar.getMotionState()) {
            case MOTION_STATE_STANDBY,
                    MOTION_STATE_STANDBY_MOVE,
                    MOTION_STATE_WALK,
                    MOTION_STATE_RUN,
                    MOTION_STATE_DASH,
                    MOTION_STATE_FALL_ON_GROUND -> true;
            default -> false;
        };
    }

    public void tick() {
        Spawn spawn;
        Run flight;
        List<Integer> pending;
        synchronized (scene) {
            var player = scene.getHost();
            var open = levels(player);
            if (run != null) {
                if (open.isEmpty()
                        || run.owner != player
                        || !open.contains(run.level)
                        || run.schedule != player.getActivityManager().getCurrentScheduleId())
                    stop(scene.getPlayerCount() > 1 ? 7 : 12);
                else {
                    if (scene.isPaused()) return;
                    int reason = run.stopReason();
                    if (reason != 0) stop(reason);
                }
            }
            flight = run;
            if (flight != null) {
                if (!flight.entered || flight.outsideCurrent != 0) return;
                pending = flight.targets.plan();
                if (pending.isEmpty()) return;
                spawn = null;
            } else {
                pending = List.of();
                spawn = plan(player, open);
                if (spawn == null) return;
            }
        }
        if (flight != null) {
            var batch = flight.targets.prepare(pending);
            synchronized (scene) {
                // The player can change avatar, schedule or scene while IDs are allocated.
                if (run == flight && canUseTargets(flight, flight.owner)) flight.targets.publish(batch);
            }
            return;
        }
        // Entity IDs take the World monitor. Logout holds World before Scene, so never
        // construct the gate while holding Scene. Revalidate before publishing it.
        var candidate = new Entrance(spawn.level, spawn.position);
        synchronized (scene) {
            if (run != null
                    || entrance != spawn.previous
                    || !levels(spawn.player).contains(spawn.level)
                    || !missing(spawn.level)
                    || !(horizontal(spawn.player.getPosition(), spawn.position) <= 70)) return;
            removeEntrance();
            entrance = candidate;
            scene.addEntities(entrance.parts());
            Grasscutter.getLogger()
                    .info(
                            "[BorealFlurry] spawned gallery={} entity={} control={} pos={}",
                            spawn.level.galleryId(),
                            entrance.getId(),
                            entrance.control == null ? 0 : entrance.control.getId(),
                            spawn.position);
        }
    }

    private boolean canUseTargets(Run active, Player player) {
        return active.owner == player
                && active.entered
                && !scene.isPaused()
                && active.avatar == player.getTeamManager().getCurrentAvatarEntity()
                && active.avatar.isAlive()
                && scene.getEntities().get(active.avatar.getId()) == active.avatar
                && active.avatar.getMotionState() == MotionState.MOTION_STATE_OCEAN_CURRENT
                && levels(player).contains(active.level)
                && active.schedule == player.getActivityManager().getCurrentScheduleId();
    }

    private static double horizontal(Position a, Position b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    private Spawn plan(Player player, List<CurrentLevel> open) {
        if (open.isEmpty() || !GameData.getGadgetDataMap().containsKey(GATE)) {
            removeEntrance();
            return null;
        }
        var pos = player.getPosition();
        for (var level : open) {
            var center = level.center();
            double distance = horizontal(pos, center);
            boolean same = entrance != null && entrance.level == level && entrance.present();
            if (!(distance <= (same ? 70 : 50)) || !Float.isFinite(pos.getY()) || !missing(level))
                continue;

            // Map heights are approximate. Only sample the ground very close to the marker.
            // Never use the air route's first point or track a flying avatar.
            boolean onGround =
                    distance <= 5 && grounded(player.getTeamManager().getCurrentAvatarEntity());
            if (same && (!onGround || Math.abs(entrance.getPosition().getY() - pos.getY()) < 1.75))
                return null;
            if (onGround) center.setY(pos.getY());
            return new Spawn(player, level, center, entrance);
        }
        removeEntrance();
        return null;
    }

    /** A second interaction phase may arrive after the active gate has disappeared. */
    public boolean acknowledge(Player player, GadgetInteractReq request) {
        synchronized (scene) {
            if (run == null || run.owner != player || run.ticks > 3) return false;
            var part = run.gate.requestedPart(request);
            if (part == null) return false;
            player.sendPacket(
                    new PacketGadgetInteractRsp(part, InteractType.INTERACT_TYPE_NONE, request.getOpType()));
            return true;
        }
    }

    /**
     * The F button uses WidgetMPSupport. The client can forward the mixin itself or execute its
     * success actions locally. In the latter case the gate can be both owner and target. Only the
     * live entrance may trigger a run. Keep normal modifier processing intact.
     */
    public boolean onAbility(Player player, AbilityInvokeEntry entry) {
        if (run != null) {
            synchronized (scene) {
                var active = run;
                if (active != null
                        && active.targets.owns(entry.getEntityId())
                        && canUseTargets(active, player)) return active.targets.onAbility(entry);
                return false;
            }
        }
        var type = entry.getArgumentType();
        int local = entry.getHead().getLocalId();
        boolean widget = type == AbilityInvokeArgument.ABILITY_INVOKE_ARGUMENT_MIXIN_WIDGET_MP_SUPPORT;
        boolean modifier = type == AbilityInvokeArgument.ABILITY_INVOKE_ARGUMENT_META_MODIFIER_CHANGE;
        boolean buttonAction = entry.getArgumentTypeValue() == 0 && (local & 511) == BUTTON;
        if (!widget && !modifier && !buttonAction) return false;

        synchronized (scene) {
            var gate = entrance;
            if (gate == null || player != scene.getHost()) return false;
            int source = entry.getEntityId(), target = entry.getHead().getTargetId();
            int id = gate.getId();
            if (source != id && target != id) return false;
            var avatar = player.getTeamManager().getCurrentAvatarEntity();
            if (avatar == null) return false;

            if (modifier) {
                if (source == avatar.getId() && target == id && isAvatarSign(entry))
                    start(player, gate, null, "avatar-sign");
                return false;
            }

            boolean bound =
                    source == id && (target == 0 || target == id || target == avatar.getId())
                            || source == avatar.getId() && target == id;
            if (bound && (widget && local == BUTTON || buttonAction && (local >>> 15) == ENTER_ACTION)) {
                start(player, gate, null, widget ? "widget" : "enter-action");
                return true;
            }
            if (gate.traceCount++ < 4)
                Grasscutter.getLogger()
                        .info(
                                "[BorealFlurry] unmatched gallery={} arg={} local={} entity={} ref={}",
                                gate.level.galleryId(),
                                entry.getArgumentTypeValue(),
                                local,
                                source,
                                target);
            return false;
        }
    }

    // The two entrance effects are applied on spawn. Only Avatar_Sign is added to the
    // current avatar after the button's movement check succeeds. A removal never starts a run.
    private static boolean isAvatarSign(AbilityInvokeEntry entry) {
        if (entry.getHead().getInstancedModifierId() == 0 || entry.getHead().getIsServerbuffModifier())
            return false;
        try {
            var change = AbilityMetaModifierChange.parseFrom(entry.getAbilityData());
            if (change.getAction() != ModifierAction.MODIFIER_ACTION_ADDED
                    || change.getModifierLocalId() != AVATAR_SIGN) return false;
            var name = change.getParentAbilityName();
            return name.hasHash() && name.getHash() == GATE_HASH
                    || name.hasStr() && GATE_ABILITY.equals(name.getStr());
        } catch (com.google.protobuf.InvalidProtocolBufferException ignored) {
            return false;
        }
    }

    private void start(Player player, Entrance gate, GadgetInteractReq request, String via) {
        synchronized (scene) {
            if (request != null && acknowledge(player, request)) return;
            var part = request == null ? gate : gate.requestedPart(request);
            if (gate != entrance
                    || run != null
                    || part == null
                    || !gate.present()
                    || !gate.enabled()
                    || !levels(player).contains(gate.level)
                    || !missing(gate.level)
                    || !(player.getPosition().computeDistance(gate.getPosition()) <= 6)) {
                if (gate.traceCount++ < 4)
                    Grasscutter.getLogger()
                            .info(
                                    "[BorealFlurry] rejected gallery={} via={} distance={} active={}",
                                    gate.level.galleryId(),
                                    via,
                                    player.getPosition().computeDistance(gate.getPosition()),
                                    gate == entrance);
                if (request != null) player.sendPacket(new PacketGadgetInteractRsp());
                return;
            }
            var avatar = player.getTeamManager().getCurrentAvatarEntity();
            if (avatar == null
                    || !avatar.isAlive()
                    || scene.getEntities().get(avatar.getId()) != avatar) {
                if (gate.traceCount++ < 4)
                    Grasscutter.getLogger()
                            .info(
                                    "[BorealFlurry] avatar not ready gallery={} via={}", gate.level.galleryId(), via);
                if (request != null) player.sendPacket(new PacketGadgetInteractRsp());
                return;
            }
            if (request != null)
                player.sendPacket(
                        new PacketGadgetInteractRsp(
                                part, InteractType.INTERACT_TYPE_NONE, request.getOpType()));
            run = new Run(player, avatar, gate);
            removeEntrance();
            player.sendPacket(new PacketAbilityChangeNotify(avatar));
            player.sendPacket(new PacketServerGlobalValueChangeNotify(run.teamId, AIR_CURRENT, 1f));
            ActivityEntryMessages48.galleryStarted(player, gate.level.galleryId());
            ActivityEntryMessages48.currentBoard(
                    player, gate.level.galleryId(), java.time.Instant.now().getEpochSecond());
            ActivityEntryMessages48.enterOceanCurrent(player, gate.level.routeId(), gate.level.speed());
            Grasscutter.getLogger()
                    .info(
                            "[BorealFlurry] start gallery={} route={} via={}",
                            gate.level.galleryId(),
                            gate.level.routeId(),
                            via);
        }
    }

    public void addAbility(EntityAvatar avatar, AbilityControlBlock.Builder block) {
        var active = run;
        if (active == null || active.avatar != avatar) return;
        for (int skill : SKILLS) {
            if (block.getAbilityEmbryoListList().stream().anyMatch(a -> a.getAbilityNameHash() == skill))
                continue;
            block.addAbilityEmbryoList(
                    AbilityEmbryo.newBuilder()
                            .setAbilityId(block.getAbilityEmbryoListCount() + 1)
                            .setAbilityNameHash(skill)
                            .setAbilityOverrideNameHash(GameConstants.DEFAULT_ABILITY_NAME));
        }
    }

    private void stop(int reason) {
        var active = run;
        run = null;
        boolean finished = false;
        try {
            active.targets.clear();
            if (reason == 9 && active.entered) finished = active.targets.finish(active.schedule);
        } finally {
            ActivityEntryMessages48.galleryStopped(active.owner, active.level.galleryId(), reason);
            active.owner.sendPacket(
                    new PacketServerGlobalValueChangeNotify(active.teamId, AIR_CURRENT, 0f));
            if (active.owner.getScene() == scene
                    && scene.getEntities().get(active.avatar.getId()) == active.avatar)
                active.owner.sendPacket(new PacketAbilityChangeNotify(active.avatar));
        }
        Grasscutter.getLogger()
                .info("[BorealFlurry] stop gallery={} reason={}", active.level.galleryId(), reason);
        if (finished) {
            var manager = active.owner.getActivityManager();
            active.owner.sendPacket(new PacketActivityInfoNotify(manager.getInfoProtoByActivityId(2032)));
        }
    }

    void leave(Player player) {
        synchronized (scene) {
            if (run != null && run.owner == player) stop(5);
            if (scene.getHost() == player) removeEntrance();
        }
    }
}
