package emu.grasscutter.game.activity;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import emu.grasscutter.game.activity.condition.ActivityConditionExecutor;
import emu.grasscutter.net.proto.ActivityInfoOuterClass.ActivityInfo;
import emu.grasscutter.net.proto.ActivityWatcherInfoOuterClass.ActivityWatcherInfo;
import emu.grasscutter.net.proto.PhotoActivityDetailInfoOuterClass.PhotoActivityDetailInfo;
import emu.grasscutter.net.proto.PhotoPosDataOuterClass.PhotoPosData;
import emu.grasscutter.net.proto.GroupLinkBundleOuterClass.GroupLinkBundle;
import emu.grasscutter.net.proto.VectorOuterClass.Vector;
import emu.grasscutter.utils.helpers.DateHelper;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Dew-Kissed Chapter uses one map marker per open photo position. */
public final class PhotographActivity48 {
    public record Target(int configId, Vector position) {}
    public record Spot(int id, int openDay, int groupId, int configId, int galleryId,
                       int watcherId, GroupLinkBundle marker, List<Target> targets) {}
    private static final List<Spot> POSITIONS = load();
    private PhotographActivity48() {}

    private static Vector position(JsonObject point) {
        return Vector.newBuilder().setX(point.get("x").getAsFloat())
                .setY(point.get("y").getAsFloat()).setZ(point.get("z").getAsFloat()).build();
    }

    private static List<Spot> load() {
        var result = new ArrayList<Spot>();
        try (var input = PhotographActivity48.class.getResourceAsStream("/proto48/photograph-5201.json")) {
            if (input == null) throw new IllegalStateException("Missing photo positions");
            for (var element : JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonArray()) {
                var row = element.getAsJsonObject();
                // The camera UI looks up three local presets by gallery ID. Each has the same
                // fixed pivot. The fallback targets are in the intersection of their views.
                var targets = new ArrayList<Target>();
                for (var entry : row.getAsJsonArray("targets")) {
                    var point = entry.getAsJsonObject();
                    targets.add(new Target(point.get("configId").getAsInt(), position(point)));
                }
                var marker = GroupLinkBundle.newBuilder()
                        .setBundleId(row.get("groupLinkId").getAsInt())
                        .setSceneId(row.get("sceneID").getAsInt())
                        .setIsActivated(true)
                        .setRadius(row.get("hintRadius").getAsInt())
                        .setCenter(position(row.getAsJsonObject("center")))
                        .build();
                result.add(new Spot(row.get("id").getAsInt(), row.get("openDay").getAsInt(),
                        row.get("groupId").getAsInt(), row.get("configId").getAsInt(),
                        row.get("galleryId").getAsInt(), row.get("watcherId").getAsInt(), marker,
                        List.copyOf(targets)));
            }
            return List.copyOf(result);
        } catch (java.io.IOException exception) { throw new ExceptionInInitializerError(exception); }
    }

    public static void attach(ActivityInfo.Builder info, ActivityConfigItem config,
                              ActivityConditionExecutor conditions, ActivityManager manager) {
        var detail = PhotoActivityDetailInfo.newBuilder();
        var now = new Date();
        boolean available = config.getScheduleId() > 0 && !info.getIsFinished()
                && now.after(config.getBeginTime()) && now.before(config.getEndTime())
                && (config.getOpenTime() == null || now.after(config.getOpenTime()))
                && (config.getCloseTime() == null || now.before(config.getCloseTime()));
        long begin = Integer.toUnsignedLong(DateHelper.getUnixTime(config.getBeginTime()));
        // The page also looks up each configured objective in ActivityInfo.watcher_info_list.
        // Older saves can lack these entries. Supply display defaults without awarding progress.
        var known = new HashSet<Integer>();
        info.getWatcherInfoListList().forEach(watcher -> known.add(watcher.getWatcherId()));
        for (var row : POSITIONS) {
            if (available && known.add(row.watcherId())) {
                info.addWatcherInfoList(ActivityWatcherInfo.newBuilder()
                        .setWatcherId(row.watcherId()).setTotalProgress(1));
            }
            long openTime = begin + (row.openDay() - 1L) * 86400L;
            var position = PhotoPosData.newBuilder().setPosId(row.id()).setOpenTime((int) openTime);
            if (available && conditions.meetsCondition(5201000 + row.openDay())) {
                position.setIsOpen(true).setCenter(row.marker().getCenter())
                        .setIsView(manager != null && manager.hasViewedPhoto(config.getScheduleId(), row.id()));
            }
            detail.addPhotoPosDataList(position);
        }
        info.setPhotoInfo(detail);
    }

    public static List<Spot> spots() {
        return POSITIONS;
    }

    /** The 4.8 map only indexes activated pins, including before and after a photo challenge. */
    static void appendNavigation(ActivityManager manager, List<GroupLinkBundle> bundles) {
        if (!manager.getPlayerActivityDataMap().containsKey(5201)
                || !manager.isActivityActive(5201) || !manager.isActivityOpen(5201)) return;
        var info = manager.getInfoProtoByActivityId(5201);
        if (info == null || info.getIsFinished()) return;
        var open = new HashSet<Integer>();
        info.getPhotoInfo().getPhotoPosDataListList().stream().filter(PhotoPosData::getIsOpen)
                .forEach(position -> open.add(position.getPosId()));
        for (var position : POSITIONS) {
            if (open.contains(position.id())) bundles.add(position.marker());
        }
    }
}
