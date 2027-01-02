package emu.grasscutter.game.quest;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.world.Position;
import emu.grasscutter.scripts.ScriptLoader;
import java.util.Map;
import java.util.regex.Pattern;
import lombok.Setter;

/** The 4.8 ShareConfig embeds the transform, including points absent from the old dummy table. */
public record QuestPoint48(int scene, Position pos, Position rot) {
    private static final Pattern POINT = Pattern.compile("\\[([0-9]+)_[0-9]+:([^\\]]+)\\]");

    @Setter
    public static final class Transform {
        private Position pos, rot;
    }

    private static final class NamedPoints {
        static final Map<String, Transform> SCENE_100 = load();

        static Map<String, Transform> load() {
            try {
                var bindings = ScriptLoader.getEngine().createBindings();
                var script = ScriptLoader.getScript("Scene/100/scene100_dummy_points.lua");
                if (script == null) return Map.of();
                ScriptLoader.eval(script, bindings);
                return ScriptLoader.getSerializer().toMap(Transform.class, bindings.get("dummy_points"));
            } catch (Exception ex) {
                emu.grasscutter.Grasscutter.getLogger().warn("[FairyQuest] Cannot load scene 100 points", ex);
                return Map.of();
            }
        }
    }

    public static QuestPoint48 parse(int scene, String value) {
        if (scene <= 0 || value == null) return null;
        if (scene == 100 && value.startsWith("DUMMY_POS ")) {
            var transform = NamedPoints.SCENE_100.get(value);
            return transform == null || transform.pos == null ? null
                    : new QuestPoint48(scene, transform.pos.clone(),
                            transform.rot == null ? new Position() : transform.rot.clone());
        }
        var match = POINT.matcher(value);
        if (!match.matches() || !match.group(1).equals(String.valueOf(scene))) return null;
        var parts = match.group(2).split(",", -1);
        if (parts.length != 3 && parts.length != 6) return null;
        try {
            float[] xyz = new float[6];
            for (int i = 0; i < parts.length; i++) {
                xyz[i] = Float.parseFloat(parts[i]);
                if (!Float.isFinite(xyz[i])) return null;
            }
            return new QuestPoint48(scene, new Position(xyz[0], xyz[1], xyz[2]),
                    new Position(xyz[3], xyz[4], xyz[5]));
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    public static QuestPoint48 transmit(int step, int pointId) {
        var config = GameData.getTeleportDataMap().get(step);
        if (config == null || config.getTransmit_points() == null) return null;
        var points = config.getTransmit_points();
        if (pointId == 0 && points.size() == 1)
            return parse(points.get(0).getScene_id(), points.get(0).getPos());
        for (var point : points) {
            if (point.getPoint_id() == (pointId == 0 ? 1 : pointId))
                return parse(point.getScene_id(), point.getPos());
        }
        return null;
    }
}
