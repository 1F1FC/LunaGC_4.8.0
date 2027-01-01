package emu.grasscutter.game.world;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.google.protobuf.InvalidProtocolBufferException;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto.AbilityInvokeEntryOuterClass.AbilityInvokeEntry;
import emu.grasscutter.net.proto.AbilityMetaModifierChangeOuterClass.AbilityMetaModifierChange;
import emu.grasscutter.net.proto.AbilityMetaSetKilledStateOuterClass.AbilityMetaSetKilledState;
import emu.grasscutter.net.proto.AbilityScalarValueEntryOuterClass.AbilityScalarValueEntry;
import emu.grasscutter.net.proto.AbilityStringOuterClass.AbilityString;
import emu.grasscutter.net.proto.ModifierActionOuterClass.ModifierAction;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.net.proto48.ActivityDetails48.CurrentLevel;
import emu.grasscutter.net.proto48.ActivityEntryMessages48;
import emu.grasscutter.utils.Utils;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Per-flight targets for missing scene 100 scripts. All state changes use the scene lock. */
final class BorealFlurryTargets48 {
    private static final int NORMAL = 70291191, CHARGED = 70291192, BLAST = 70291205, RING = 70291204;
    private static final Map<Integer, List<Wave>> COURSES = load();
    private final Map<Integer, Target> live = new HashMap<>();
    private final BitSet spawned = new BitSet(), passed = new BitSet();
    private final Scene scene;
    private final CurrentLevel level;
    private final Player player;
    private final List<Wave> waves;
    private int score, regular, charged, explosive, collisions;
    private boolean announced;

    private static final class Wave {
        float x, y, z, yaw, pitch;
        String pattern;

        Position center() {
            return new Position(x, y, z);
        }
    }

    private static Map<Integer, List<Wave>> load() {
        var type = new TypeToken<Map<Integer, List<Wave>>>() {}.getType();
        try (var input =
                BorealFlurryTargets48.class.getResourceAsStream("/proto48/boreal-flurry.json")) {
            if (input == null) throw new IllegalStateException("Missing Boreal Flurry waves");
            return new Gson().fromJson(new InputStreamReader(input, StandardCharsets.UTF_8), type);
        } catch (IOException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    BorealFlurryTargets48(Scene scene, CurrentLevel level, Player player) {
        this.scene = scene;
        this.player = player;
        this.level = level;
        waves = Objects.requireNonNull(COURSES.get(level.galleryId()));
    }

    private static final class Target extends EntityGadget {
        final int wave;

        Target(Scene scene, int id, Position pos, Position rot, int group, int wave, int slot) {
            super(scene, id, pos, rot, 5001, 0);
            this.wave = wave;
            setGroupId(group);
            setConfigId(90000 + wave * 4 + slot);
            setLockHP(true);
        }

        @Override
        public boolean isInteractEnabled() {
            return false;
        }
    }

    // Follow actual travel, independent of speed and pauses. Restrict look-ahead near hairpins.
    List<Integer> plan() {
        var pos = player.getPosition();
        var next = new ArrayList<Integer>();
        int from = passed.length();
        int limit = Math.min(waves.size(), from + 4);
        for (int i = from; i < limit; ++i) {
            double distance = pos.computeDistance(waves.get(i).center());
            if (distance <= 18) passed.set(i);
            if (distance <= 55 && !spawned.get(i)) next.add(i);
        }
        for (var t : List.copyOf(live.values())) {
            if (t.wave + 2 < passed.length() || pos.computeDistance(t.getPosition()) > 78) {
                remove(t, VisionType.VISION_TYPE_REMOVE);
            }
        }
        return next;
    }

    // Allocating entity IDs takes the World lock. Do this outside synchronized(scene).
    List<Target> prepare(List<Integer> indices) {
        var result = new ArrayList<Target>();
        for (int index : indices) {
            var wave = waves.get(index);
            double yaw = Math.toRadians(wave.yaw);
            for (int slot = 0; slot < wave.pattern.length(); slot++) {
                int id =
                        switch (wave.pattern.charAt(slot)) {
                            case 'N' -> NORMAL;
                            case 'C' -> CHARGED;
                            case 'B' -> BLAST;
                            case 'R' -> RING;
                            default -> throw new IllegalStateException("Invalid target pattern");
                        };
                if (!GameData.getGadgetDataMap().containsKey(id)) continue;
                double offset =
                        (slot - (wave.pattern.length() - 1) * 0.5) * (wave.pattern.length() == 2 ? 11 : 6.5);
                var pos =
                        wave.center()
                                .addX((float) (Math.cos(yaw) * offset))
                                .addZ((float) (-Math.sin(yaw) * offset));
                result.add(
                        new Target(
                                scene,
                                id,
                                pos,
                                new Position(wave.pitch, wave.yaw, 0),
                                level.groupId(),
                                index,
                                slot));
            }
        }
        return result;
    }

    void publish(List<Target> batch) {
        batch.removeIf(
                t ->
                        spawned.get(t.wave)
                                || t.wave + 2 < passed.length()
                                || !(player.getPosition().computeDistance(t.getPosition()) <= 65));
        for (var t : batch) {
            spawned.set(t.wave);
            live.put(t.getId(), t);
        }
        scene.addEntities(batch);
        if (!batch.isEmpty() && !announced) {
            announced = true;
            Grasscutter.getLogger()
                    .info(
                            "[BorealFlurry] targets gallery={} count={} waves={}",
                            level.galleryId(),
                            batch.size(),
                            waves.size());
        }
    }

    private void remove(Target t, VisionType vision) {
        live.remove(t.getId());
        if (scene.getEntities().get(t.getId()) == t) scene.removeEntity(t, vision);
    }

    private enum Event {
        HIT,
        COLLISION,
        NONE
    }

    private static boolean matches(AbilityString name, String key) {
        return name.hasHash() && name.getHash() == Utils.abilityHash(key)
                || name.hasStr() && name.getStr().equals(key);
    }

    private static Event event(Target t, AbilityInvokeEntry entry) {
        try {
            switch (entry.getArgumentType()) {
                case ABILITY_INVOKE_ARGUMENT_META_GLOBAL_FLOAT_VALUE -> {
                    var value = AbilityScalarValueEntry.parseFrom(entry.getAbilityData());
                    if (matches(value.getKey(), "GV_Dead")) {
                        if (value.getFloatValue() == 2f) return Event.COLLISION;
                        if (value.getFloatValue() == 1f) return Event.HIT;
                    }
                    if (matches(value.getKey(), "GV_HitCount")
                            && (value.getFloatValue() == 1f || value.getFloatValue() == 4f)) return Event.HIT;
                }
                case ABILITY_INVOKE_ARGUMENT_META_MODIFIER_CHANGE -> {
                    if (entry.getHead().getInstancedModifierId() == 0
                            || entry.getHead().getIsServerbuffModifier()) return Event.NONE;
                    var change = AbilityMetaModifierChange.parseFrom(entry.getAbilityData());
                    if (change.getAction() != ModifierAction.MODIFIER_ACTION_ADDED) return Event.NONE;
                    var name = change.getParentAbilityName();
                    int index = change.getModifierLocalId();
                    // StartEffect (0) also runs on appearance. Only TryKillSelf (1) follows a hit.
                    if (index == 1 && matches(name, t.getGadgetData().getJsonName())) return Event.HIT;
                    if (index == 0
                            && (matches(name, "Bullet_OceanCurrent_Laser")
                                    || t.getGadgetId() != CHARGED && matches(name, "Bullet_OceanCurrent")))
                        return Event.HIT;
                }
                case ABILITY_INVOKE_ARGUMENT_META_SET_KILLED_SETATE -> {
                    if (AbilityMetaSetKilledState.parseFrom(entry.getAbilityData()).getKilled())
                        return Event.HIT;
                }
                default -> {}
            }
        } catch (InvalidProtocolBufferException ignored) {
            // A malformed effect cannot complete a target.
        }
        return Event.NONE;
    }

    boolean owns(int entityId) {
        var target = live.get(entityId);
        return target != null
                && target.getGadgetId() != RING
                && scene.getEntities().get(entityId) == target;
    }

    boolean onAbility(AbilityInvokeEntry entry) {
        var t = live.get(entry.getEntityId());
        var event = event(t, entry);
        if (event == Event.NONE) return false;
        boolean collision = event == Event.COLLISION;
        if (!(player.getPosition().computeDistance(t.getPosition()) <= (collision ? 14 : 55)))
            return true;
        if (collision) {
            collisions++;
            score = Math.max(0, score - 50);
            remove(t, VisionType.VISION_TYPE_REMOVE);
        } else {
            hit(t);
            if (t.getGadgetId() == BLAST) {
                for (var near : List.copyOf(live.values())) {
                    if (near.wave == t.wave
                            && near.getGadgetId() != RING
                            && scene.getEntities().get(near.getId()) == near
                            && near.getPosition().computeDistance(t.getPosition()) <= 10) hit(near);
                }
            }
        }
        ActivityEntryMessages48.currentScore(player, level.galleryId(), score);
        Grasscutter.getLogger()
                .info(
                        "[BorealFlurry] {} gallery={} wave={} gadget={} score={}",
                        event,
                        level.galleryId(),
                        t.wave + 1,
                        t.getGadgetId(),
                        score);
        return true;
    }

    private void hit(Target t) {
        switch (t.getGadgetId()) {
            case NORMAL -> regular++;
            case CHARGED -> charged++;
            case BLAST -> explosive++;
            default -> throw new IllegalArgumentException("Not a target");
        }
        score += t.getGadgetId() == CHARGED ? 100 : 50;
        remove(t, VisionType.VISION_TYPE_DIE);
    }

    void clear() {
        var entities =
                live.values().stream()
                        .filter(t -> scene.getEntities().get(t.getId()) == t)
                        .map(t -> (emu.grasscutter.game.entity.GameEntity) t)
                        .toList();
        live.clear();
        scene.removeEntities(entities, VisionType.VISION_TYPE_REMOVE);
    }

    boolean finish(int schedule) {
        // Require travel along the route. A teleport straight to the end is not a play.
        if (passed.cardinality() < waves.size() / 2 || passed.length() < waves.size() - 2) return false;
        var data = player.getActivityManager().getPlayerActivityDataMap().get(2032);
        if (data == null) return false;
        boolean best = data.recordCurrentResult(schedule, level.levelId(), score);
        ActivityEntryMessages48.currentResult(
                player, level.levelId(), score, best, regular, charged, explosive);
        Grasscutter.getLogger()
                .info(
                        "[BorealFlurry] finish gallery={} score={} hits={} collisions={} best={}",
                        level.galleryId(),
                        score,
                        regular + charged + explosive,
                        collisions,
                        best);
        return true;
    }
}
