package emu.grasscutter.game.world;

import static emu.grasscutter.game.quest.enums.QuestContent.*;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.quest.QuestData;
import emu.grasscutter.game.quest.*;
import emu.grasscutter.scripts.ScriptLoader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import lombok.Setter;

/** Resolves the bundled Lua fixtures against the installed 4.8 guide and ShareConfig data. */
public final class FairyTalesQuestRules48 {
    @Setter
    public static class Action {
        int model, device, option = 7;
        boolean hit;
        float dx, dz;
    }

    @Setter
    public static class Rule {
        int scene = 100, at, to, transfer, point = 1, group, model, item;
        int alternate, entry, exit, via, npc, giving;
        int modelAt, headingFrom, headingTo, operator, platform;
        int option = 7, device, conductor, depart, rideSeconds, movingModel, carriage, rearModel;
        float floor, modelY, rearZ;
        boolean battle, puzzle, clock, prop, localOrigin, parked, posts;
        String pos, dest, platformPos, modelPos, railEnd;
        Position seat;
        List<Action> actions = List.of();
    }

    record Target(Rule rule, int group, int config, Position pos, QuestPoint48 visual,
                  Position platform, QuestPoint48 destination, String key) {}

    private static final Rule DEFAULT = new Rule();
    private static final Map<String, Rule> RULES = load();

    private static Map<String, Rule> load() {
        try (var stream = FairyTalesQuestRules48.class.getResourceAsStream("/proto48/fairy-tales-quests.lua")) {
            var engine = ScriptLoader.getEngine();
            var bindings = engine.createBindings();
            var script = engine.compile(new InputStreamReader(stream, StandardCharsets.UTF_8));
            ScriptLoader.eval(script, bindings);
            var rules = ScriptLoader.getSerializer().toMap(Rule.class, bindings.get("fairy_quest_rules"));
            if (rules.isEmpty()) throw new IllegalStateException("Missing quest rule table");
            Grasscutter.getLogger().info("[FairyQuest] Loaded {} scene rules", rules.size());
            return Map.copyOf(rules);
        } catch (Exception error) {
            Grasscutter.getLogger().error("[FairyQuest] Could not load quest fixtures", error);
            return Map.of();
        }
    }

    static QuestPoint48 guide(int id) {
        var data = GameData.getQuestDataMap().get(id);
        var guide = data == null ? null : data.getGuide();
        if (guide == null || guide.getParam() == null || guide.getParam().isEmpty()) return null;
        var params = guide.getParam();
        if ("QUEST_GUIDE_GADGET".equals(guide.getType()) && params.size() >= 3) {
            return QuestPoint48.parse(guide.getGuideScene(),
                    "[" + guide.getGuideScene() + "_0:" + params.get(2).replace(':', ',') + "]");
        }
        return QuestPoint48.parse(guide.getGuideScene(), params.get(0));
    }

    private static QuestPoint48 dungeon(int index) {
        var data = GameData.getTeleportDataMap().get(4016415);
        if (data == null || data.getTransmit_points_enter_dungeon() == null) return null;
        for (var point : data.getTransmit_points_enter_dungeon()) {
            if (point.getPoint_id() != index) continue;
            var dungeon = GameData.getDungeonDataMap().get(point.getDungeon_id());
            return dungeon == null ? null : QuestPoint48.parse(dungeon.getSceneId(), point.getPos());
        }
        return null;
    }

    private static QuestPoint48 source(int id, Rule rule) {
        if (rule.pos != null) return QuestPoint48.parse(rule.scene, rule.pos);
        if (rule.entry > 0) return dungeon(rule.entry);
        if (rule.via > 0) return QuestPoint48.transmit(rule.via, 0);
        if (rule.npc > 0) {
            var data = GameData.getTeleportDataMap().get(rule.npc);
            if (data == null || data.getNpcs() == null || data.getNpcs().isEmpty()) return null;
            return QuestPoint48.parse(rule.scene, data.getNpcs().get(0).getPos());
        }
        return guide(rule.at > 0 ? rule.at : id);
    }

    private static QuestPoint48 destination(Rule rule) {
        if (rule.dest != null) return QuestPoint48.parse(rule.scene, rule.dest);
        if (rule.exit > 0) return dungeon(rule.exit);
        if (rule.transfer > 0) return QuestPoint48.transmit(rule.transfer, rule.point);
        return rule.to > 0 ? guide(rule.to) : null;
    }

    static Target resolve(QuestData step, int scene, Position player) {
        int id = step.getId();
        var rule = RULES.getOrDefault(String.valueOf(id), DEFAULT);
        if (rule.scene != scene || !FairyTalesQuest48.supports(step.getMainId())) return null;
        String key = null;
        int group = rule.group, config = id;
        for (var cond : step.getFinishCond()) {
            if (cond.getType() == QUEST_CONTENT_LUA_NOTIFY) key = cond.getParamStr();
            if (cond.getType() == QUEST_CONTENT_GADGET_STATE_CHANGE && cond.getParam().length >= 2) {
                group = cond.getParam()[0];
                config = cond.getParam()[1];
            }
        }
        if (rule == DEFAULT && key == null) return null;
        if (rule.item != 0 && step.getFinishCond().stream().noneMatch(c ->
                c.getType() == QUEST_CONTENT_OBTAIN_ITEM && c.getParam()[0] == rule.item)) return null;
        if (rule.giving != 0 && step.getFinishCond().stream().noneMatch(c ->
                c.getType() == QUEST_CONTENT_FINISH_ITEM_GIVING && c.getParam()[0] == rule.giving)) return null;
        var anchor = rule.localOrigin ? new QuestPoint48(scene, player.clone().addX(2), new Position())
                : source(id, rule);
        if (rule.alternate > 0) {
            var alternate = QuestPoint48.transmit(rule.alternate, 1);
            if (alternate != null && alternate.scene() == scene && (anchor == null
                    || alternate.pos().computeDistance(player) < anchor.pos().computeDistance(player))) {
                anchor = alternate;
            }
        }
        if (anchor == null || anchor.scene() != scene) return null;
        var guide = step.getGuide();
        if (guide != null && "QUEST_GUIDE_GADGET".equals(guide.getType())
                && guide.getParam() != null && guide.getParam().size() >= 2) {
            try {
                group = Integer.parseInt(guide.getParam().get(0));
                config = Integer.parseInt(guide.getParam().get(1));
            } catch (NumberFormatException invalid) {
                return null;
            }
        }
        // A ticket stand, a deck interaction and the carriage pivot have different heights.
        var visual = rule.modelPos != null ? QuestPoint48.parse(scene, rule.modelPos)
                : rule.modelAt > 0 ? guide(rule.modelAt) : anchor;
        if (visual == null || visual.scene() != scene) return null;
        if (rule.modelY != 0)
            visual = new QuestPoint48(scene, visual.pos().clone().setY(rule.modelY), visual.rot());
        if (rule.headingFrom > 0) {
            var from = guide(rule.headingFrom);
            var to = guide(rule.headingTo);
            if (from == null || to == null || from.scene() != scene || to.scene() != scene) return null;
            double yaw = Math.toDegrees(Math.atan2(to.pos().getX() - from.pos().getX(),
                    to.pos().getZ() - from.pos().getZ()));
            visual = new QuestPoint48(scene, visual.pos(), new Position(0, (float) yaw, 0));
        }
        var interaction = anchor.pos().clone();
        if (rule.floor != 0) interaction.setY(rule.floor);
        var platform = rule.platform > 0 ? guide(rule.platform) : QuestPoint48.parse(scene, rule.platformPos);
        var dest = destination(rule);
        if (dest == null && (rule.exit > 0 || rule.dest != null || rule.transfer > 0 || rule.to > 0))
            return null;
        if (dest == null && key == null && !rule.prop && rule.item == 0 && rule.giving == 0) return null;
        return new Target(rule, group, config, interaction, visual,
                platform != null && platform.scene() == scene ? platform.pos() : null, dest, key);
    }
}
