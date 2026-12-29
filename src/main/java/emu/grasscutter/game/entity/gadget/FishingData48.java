package emu.grasscutter.game.entity.gadget;

import com.google.gson.Gson;
import emu.grasscutter.config.Configuration;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.scripts.data.*;
import emu.grasscutter.utils.FileUtils;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

/** Stock and missing fishing metadata for the distributed 4.8 scene scripts. */
public final class FishingData48 {
    private static final int SHOAL = 70950099;

    static final class Stock {
        int count;
        Map<Integer, Integer> day;
        Map<Integer, Integer> night;
    }

    private static final class Site {
        int pool;
        List<Integer> areas;
        Position position;

        void apply(SceneGadget gadget) {
            gadget.fishing_id = pool;
            gadget.fishing_areas = areas;
        }
    }

    private static final class Catalog {
        Map<Integer, Integer> monsters;
        Map<Integer, Stock> stocks;
        Map<Integer, Site> groups;
        List<Site> supplemental;
    }

    private static final Catalog DATA = load();

    private FishingData48() {}

    private static Catalog load() {
        try (var stream = FishingData48.class.getResourceAsStream("/proto48/fishing-pools.json")) {
            return new Gson()
                    .fromJson(
                            new InputStreamReader(Objects.requireNonNull(stream), StandardCharsets.UTF_8),
                            Catalog.class);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    static Stock stock(int pool) {
        return DATA.stocks.get(pool);
    }

    static int monster(int fish) {
        return DATA.monsters.getOrDefault(fish, 0);
    }

    /** Link existing, unlisted single-gadget groups before the scene builds its visibility grid. */
    public static void linkGroups(SceneBlock block) {
        if (block.sceneId != 3 || block.id < 3401 || block.id > 3409) return;
        DATA.groups.forEach(
                (id, site) -> {
                    if (id / 1000 % 10000 != block.id || block.groups.containsKey(id)) return;
                    if (!Files.isRegularFile(FileUtils.getScriptPath("Scene/3/scene3_group" + id + ".lua")))
                        return;
                    var group = SceneGroup.of(id);
                    group.pos = site.position.clone();
                    group.block_id = block.id;
                    block.groups.put(id, group);
                });
    }

    public static void prepareSuites(SceneGroup group) {
        // Tsurumi's first suite is empty until the island quest advances.
        if (group.id == 133223371
                && !Configuration.GAME_OPTIONS.questing.enabled
                && group.init_config != null
                && group.init_config.suite == 1
                && group.getSuiteByIndex(2) != null
                && group.getSuiteByIndex(1).gadgets.isEmpty()
                && group.getSuiteByIndex(2).gadgets.contains(371001)) {
            group.init_config.suite = 2;
        }
        // The distributed Apam Woods group keeps both water levels in garbages, with empty suites.
        if (group.id != 133303151
                || !group.gadgets.isEmpty()
                || group.getGarbageGadgets() == null
                || group.suites.size() != 3) return;
        var initial = group.getSuiteByIndex(1);
        initial.gadgets = new ArrayList<>(initial.gadgets);
        for (var gadget : group.getGarbageGadgets()) {
            if (gadget.fishing_id != 4007 && gadget.fishing_id != 4008) continue;
            group.gadgets.put(gadget.config_id, gadget);
            initial.gadgets.add(gadget.config_id);
            var waterLevel = group.getSuiteByIndex(gadget.fishing_id == 4007 ? 2 : 3);
            waterLevel.gadgets = List.of(gadget.config_id);
        }
    }

    public static void complete(int groupId, SceneGadget gadget) {
        if (gadget.gadget_id != SHOAL) return;
        var site = DATA.groups.get(groupId);
        if (site != null && gadget.fishing_id == 0) {
            site.apply(gadget);
        } else if (groupId == 133314078
                && gadget.fishing_id == 4006
                && gadget.fishing_areas.equals(List.of(300069))) {
            // The old desert placeholder reuses Yazadaha Pool and sits 57m from the bank.
            gadget.fishing_id = 4012;
            gadget.fishing_areas = List.of(300069, 300075);
            gadget.pos = new Position(-187f, -49f, 4821f);
        }
    }

    /** Eight banks have fishing areas but no group Lua. Prefer a real pool if a pack adds one. */
    public static void updateSupplemental(Scene scene, Map<Integer, EntityGadget> spawned) {
        if (scene.getId() != 3 || !GameData.getGadgetDataMap().containsKey(SHOAL)) return;
        for (var site : DATA.supplemental) {
            var pos = site.position;
            var current = spawned.get(site.pool);
            boolean nearby =
                    scene.getPlayers().stream()
                            .anyMatch(p -> p.getPosition().computeDistance(pos) <= (current == null ? 80 : 100));
            if (current == null && !nearby) continue;
            boolean replaced =
                    nearby
                            && scene.getEntities().values().stream()
                                    .anyMatch(
                                            e ->
                                                    e != current
                                                            && e instanceof EntityGadget other
                                                            && other.getContent() instanceof GadgetFishPool pool
                                                            && pool.getPoolId() == site.pool);
            if (!nearby || replaced) {
                if (current != null) {
                    spawned.remove(site.pool);
                    scene.removeEntity(current, VisionType.VISION_TYPE_REMOVE);
                }
                continue;
            }
            if (current != null && scene.isInScene(current)) continue;
            var meta = new SceneGadget();
            meta.gadget_id = SHOAL;
            meta.pos = pos.clone();
            site.apply(meta);
            var gadget = new EntityGadget(scene, SHOAL, pos);
            gadget.setMetaGadget(meta);
            gadget.buildContent();
            scene.addEntity(gadget);
            spawned.put(site.pool, gadget);
        }
    }
}
