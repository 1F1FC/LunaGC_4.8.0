package emu.grasscutter.net.proto48;

import com.google.protobuf.ByteString;
import com.google.protobuf.UnknownFieldSet;
import com.google.gson.Gson;
import emu.grasscutter.game.activity.ActivityConfigItem;
import emu.grasscutter.game.activity.FairyTalesToyDraw48;
import emu.grasscutter.game.activity.PlayerActivityData;
import emu.grasscutter.game.world.Position;
import emu.grasscutter.net.proto.GroupLinkBundleOuterClass.GroupLinkBundle;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

/** Supplies required 4.8 activity objects absent from the legacy Java schema. */
public final class ActivityDetails48 {
    // Internal carrier removed by Protocol48 before writing the native ActivityInfo.
    private static final int CURRENT_RECORD_CARRIER = 60005;
    private static final int HAT_RECORD_CARRIER = 60000;
    private static final int TOY_WISH_CARRIER = 60003;
    private static final int TOY_DRAW_CARRIER = 60006;
    private static class Level { int levelId; int openDay; }
    private static class MapLevel extends Level {
        int groupLinkId, groupId, configId;
        Position center;

        public int levelId() { return levelId; }
        public int groupId() { return groupId; }
        public int configId() { return configId; }
        public Position center() { return center.clone(); }
    }
    public static final class GiftBox extends MapLevel {
        private int gadgetId, shelfGadgetId, shelfConfigId;
        private Position shelfPosition;
        private float yaw, shelfYaw;

        public int gadgetId() { return gadgetId; }
        public int shelfGadgetId() { return shelfGadgetId; }
        public int shelfConfigId() { return shelfConfigId; }
        public Position shelfPosition() { return shelfPosition.clone(); }
        public float yaw() { return yaw; }
        public float shelfYaw() { return shelfYaw; }
    }
    public static final class CurrentLevel extends MapLevel {
        private int galleryId, routeId;
        private float speed;
        private Position end;

        public int galleryId() { return galleryId; }
        public int routeId() { return routeId; }
        public float speed() { return speed; }
        public boolean atEnd(Position pos) { return pos.computeDistance(end) <= 10; }
    }
    private static final class Levels {
        List<CurrentLevel> current;
        List<GiftBox> toy;
        List<Level> hat;
        List<Level> combat;
    }
    private static final Levels LEVELS = loadLevels();

    private ActivityDetails48() {}

    private static Levels loadLevels() {
        try (var stream = ActivityDetails48.class.getResourceAsStream("/proto48/fairy-tales-levels.json")) {
            if (stream == null) throw new IllegalStateException("Missing Fairy Tales level data");
            return new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), Levels.class);
        } catch (IOException exception) { throw new ExceptionInInitializerError(exception); }
    }

    private static long value(UnknownFieldSet fields, int tag) {
        var values = fields.getField(tag).getVarintList();
        return values.isEmpty() ? 0 : values.get(0);
    }

    private static UnknownFieldSet.Field integer(long value) {
        return UnknownFieldSet.Field.newBuilder().addVarint(value).build();
    }

    private static long activityDay(long now, long firstDayStart) {
        return Math.floorDiv(now - firstDayStart, 86400) + 1;
    }

    private static long navigationDay(ActivityConfigItem config) {
        if (GAME_OPTIONS.questing.enabled || config == null || config.getActivityId() != 2032
                || config.getActivityType() != 4802 || config.getScheduleId() <= 0) return 0;
        // ActivityHandler uses beginTime for firstDayStartTime, even with a later openTime.
        long begin = config.getBeginTime().getTime() / 1000;
        return begin > 0 ? activityDay(System.currentTimeMillis() / 1000, begin) : 0;
    }

    private static <T extends MapLevel> List<T> openLevels(List<T> levels, long day) {
        if (day < 1) return List.of();
        return levels.stream().filter(level -> day >= level.openDay).toList();
    }

    public static List<CurrentLevel> openCurrentLevels(ActivityConfigItem config) {
        return openLevels(LEVELS.current, navigationDay(config));
    }

    public static List<GiftBox> openGiftBoxes(ActivityConfigItem config) {
        return openLevels(LEVELS.toy, navigationDay(config));
    }

    /** Both Boreal Flurry and the gift boxes resolve a groupLinkId before opening the map. */
    public static void appendFairyTalesNavigation(ActivityConfigItem config, List<GroupLinkBundle> bundles) {
        long day = navigationDay(config);
        if (day < 1) return;
        appendPoints(LEVELS.current, day, bundles);
        appendPoints(LEVELS.toy, day, bundles);
    }

    private static void appendPoints(List<? extends MapLevel> levels, long day, List<GroupLinkBundle> bundles) {
        for (var level : openLevels(levels, day)) {
            bundles.add(GroupLinkBundle.newBuilder().setBundleId(level.groupLinkId)
                    .setSceneId(100).setCenter(level.center.toProto()).setIsActivated(true).build());
        }
    }

    private static void addLevels(UnknownFieldSet.Builder detail, List<? extends Level> levels,
            int listTag, int idTag, int openTag, long activityDay, boolean active) {
        var entries = UnknownFieldSet.Field.newBuilder();
        for (var level : levels) {
            var entry = UnknownFieldSet.newBuilder().addField(idTag, integer(level.levelId));
            if (active && activityDay >= level.openDay) entry.addField(openTag, integer(1));
            entries.addLengthDelimited(entry.build().toByteString());
        }
        detail.addField(listTag, entries.build());
    }

    public static void attachCurrentScores(emu.grasscutter.net.proto.ActivityInfoOuterClass.ActivityInfo.Builder info,
            java.util.Map<Integer, Integer> scores) {
        if (scores.isEmpty()) return;
        var records = UnknownFieldSet.newBuilder();
        for (var level : LEVELS.current) {
            var score = scores.get(level.levelId);
            if (score != null) records.addField(level.levelId, integer(score));
        }
        info.mergeUnknownFields(UnknownFieldSet.newBuilder()
                .mergeLengthDelimitedField(CURRENT_RECORD_CARRIER, records.build().toByteString()).build());
    }

    public static void attachHatRecords(
            emu.grasscutter.net.proto.ActivityInfoOuterClass.ActivityInfo.Builder info,
            emu.grasscutter.game.activity.PlayerActivityData data, int scheduleId) {
        var entries = UnknownFieldSet.Field.newBuilder();
        data.getFairyTalesHatRecords(scheduleId).entrySet().stream()
                .sorted(java.util.Map.Entry.comparingByKey()).forEach(entry -> {
                    entries.addLengthDelimited(UnknownFieldSet.newBuilder()
                            .addField(15, integer(entry.getKey()))
                            .addField(7, integer(entry.getValue().getScore()))
                            .addField(13, integer(1)).build().toByteString());
                });
        info.mergeUnknownFields(UnknownFieldSet.newBuilder()
                .addField(HAT_RECORD_CARRIER, entries.build()).build());
    }

    public static void attachToyDraws(
            emu.grasscutter.net.proto.ActivityInfoOuterClass.ActivityInfo.Builder info,
            PlayerActivityData data, int schedule) {
        var counts = data.getFairyTalesDraws(schedule);
        if (counts.isEmpty()) return;
        var records = UnknownFieldSet.newBuilder();
        for (var area : LEVELS.toy) {
            int used = counts.getOrDefault(area.levelId, 0);
            if (used > 0) records.addField(area.levelId, integer(used));
        }
        data.getFairyTalesDrawnToys(schedule).stream().sorted().forEach(id ->
                records.mergeLengthDelimitedField(8, UnknownFieldSet.newBuilder()
                        .addField(1, integer(id)).build().toByteString()));
        info.mergeUnknownFields(UnknownFieldSet.newBuilder()
                .mergeLengthDelimitedField(TOY_DRAW_CARRIER, records.build().toByteString()).build());
    }

    private static ByteString toyDetail(UnknownFieldSet legacy, long day, boolean active) throws IOException {
        var saved = legacy.getField(TOY_DRAW_CARRIER).getLengthDelimitedList();
        var records = saved.isEmpty() ? UnknownFieldSet.getDefaultInstance() : UnknownFieldSet.parseFrom(saved.get(0));
        var toy = UnknownFieldSet.newBuilder();
        if (records.hasField(8)) toy.addField(8, records.getField(8));
        for (var area : LEVELS.toy) {
            var entry = UnknownFieldSet.newBuilder().addField(2, integer(area.levelId));
            if (active && day >= area.openDay) {
                // LDBKHEFHACB +0x2c is the remaining allowance, independent of the coin balance.
                long left = Math.max(0, FairyTalesToyDraw48.LIMIT - value(records, area.levelId));
                entry.addField(13, integer(1)).addField(10, integer(left));
            }
            toy.mergeLengthDelimitedField(14, entry.build().toByteString());
        }
        return toy.build().toByteString();
    }

    public static void attachToyWishes(
            emu.grasscutter.net.proto.ActivityInfoOuterClass.ActivityInfo.Builder info,
            emu.grasscutter.game.activity.PlayerActivityData data, int scheduleId) {
        var entries = UnknownFieldSet.Field.newBuilder();
        data.getFairyTalesToyWishes(scheduleId).entrySet().stream()
                .sorted(java.util.Map.Entry.comparingByKey()).forEach(entry -> entries.addLengthDelimited(
                        UnknownFieldSet.newBuilder().addField(1, integer(entry.getKey()))
                                .addField(2, integer(entry.getValue())).build().toByteString()));
        info.mergeUnknownFields(UnknownFieldSet.newBuilder().addField(TOY_WISH_CARRIER, entries.build()).build());
    }

    static byte[] complete(byte[] payload, byte[] legacyPayload) throws IOException {
        var legacy = UnknownFieldSet.parseFrom(legacyPayload);
        payload = RechargeDiskDetails48.complete(payload, legacy);
        payload = BirdBallDetails48.complete(payload, legacyPayload);
        var currentPlay = legacy.getField(60002).getLengthDelimitedList();
        if (!currentPlay.isEmpty()) {
            payload = UnknownFieldSet.parseFrom(payload).toBuilder().addField(480,
                    UnknownFieldSet.Field.newBuilder().addLengthDelimited(currentPlay.get(0)).build())
                    .build().toByteArray();
        }
        var info = UnknownFieldSet.parseFrom(payload);
        var types = info.getField(1).getVarintList();
        if (types.isEmpty() || types.get(0) != 4802L || info.hasField(1128)) {
            return payload;
        }

        var wishes = legacy.getField(TOY_WISH_CARRIER);
        if (!wishes.getLengthDelimitedList().isEmpty()) {
            info = info.toBuilder().addField(123, wishes).build();
        }
        // The Fairy Tales UI requires this oneof even during scene initialization.
        var detail = UnknownFieldSet.newBuilder()
                .addField(9, UnknownFieldSet.Field.newBuilder()
                        .addLengthDelimited(ByteString.EMPTY).build());
        if (value(info, 10) == 2032 && !GAME_OPTIONS.questing.enabled) {
            // Sandbox servers cannot finish the story prerequisites. Supply each
            // configured level, using the schedule for day gates, without inventing
            // scores, completions or reward claims. Merge only saved results below.
            long now = System.currentTimeMillis() / 1000;
            long begin = value(info, 1157);
            if (begin == 0) begin = value(info, 15);
            long day = activityDay(now, begin);
            boolean active = begin > 0 && value(info, 15) > 0 && now >= value(info, 15)
                    && now < value(info, 3)
                    && value(info, 13) == 0;
            detail.clearField(9).mergeLengthDelimitedField(9, toyDetail(legacy, day, active));
            var scores = legacy
                    .getField(CURRENT_RECORD_CARRIER).getLengthDelimitedList();
            var savedScores = scores.isEmpty() ? UnknownFieldSet.getDefaultInstance()
                    : UnknownFieldSet.parseFrom(scores.get(0));
            for (var level : LEVELS.current) {
                var entry = UnknownFieldSet.newBuilder().addField(6, integer(level.levelId));
                if (active && day >= level.openDay) entry.addField(5, integer(1));
                if (savedScores.hasField(level.levelId)) entry.addField(2, integer(1))
                        .addField(7, integer(value(savedScores, level.levelId)));
                detail.mergeLengthDelimitedField(1, entry.build().toByteString());
            }
            addLevels(detail, LEVELS.combat, 10, 13, 6, day, active);
            addLevels(detail, LEVELS.hat, 13, 15, 5, day, active);
            var saved = legacy
                    .getField(HAT_RECORD_CARRIER).getLengthDelimitedList();
            if (!saved.isEmpty()) {
                var records = new java.util.HashMap<Long, UnknownFieldSet>();
                for (var record : saved) {
                    var fields = UnknownFieldSet.parseFrom(record);
                    records.put(value(fields, 15), fields);
                }
                var levels = UnknownFieldSet.Field.newBuilder();
                for (var bytes : detail.build().getField(13).getLengthDelimitedList()) {
                    var fields = UnknownFieldSet.parseFrom(bytes);
                    var record = records.get(value(fields, 15));
                    if (record != null) fields = fields.toBuilder()
                            .addField(7, integer(value(record, 7))).addField(13, integer(1)).build();
                    levels.addLengthDelimited(fields.toByteString());
                }
                detail.clearField(13).addField(13, levels.build());
            }
        }
        return info.toBuilder()
                .addField(1128, UnknownFieldSet.Field.newBuilder()
                        .addLengthDelimited(detail.build().toByteString()).build())
                .build().toByteArray();
    }
}
