package emu.grasscutter.game.activity;

import com.esotericsoftware.reflectasm.ConstructorAccess;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.*;
import emu.grasscutter.game.activity.condition.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.*;
import emu.grasscutter.net.proto.ActivityInfoOuterClass;
import emu.grasscutter.net.proto.GroupLinkBundleOuterClass.GroupLinkBundle;
import emu.grasscutter.net.proto48.ActivityDetails48;
import emu.grasscutter.server.packet.send.PacketGroupLinkAllNotify;
import emu.grasscutter.server.packet.send.PacketActivityScheduleInfoNotify;
import emu.grasscutter.server.packet.send.PacketActivityInfoNotify;
import java.util.*;
import java.util.concurrent.*;
import lombok.Getter;

@SuppressWarnings("unchecked")
@Getter
public class ActivityManager extends BasePlayerManager {
    private static final Map<Integer, ActivityConfigItem> activityConfigItemMap;
    @Getter private static final Map<Integer, ActivityConfigItem> scheduleActivityConfigMap;
    private final Map<Integer, PlayerActivityData> playerActivityDataMap;
    private final ActivityConditionExecutor conditionExecutor;
    private boolean navigationPublished;
    // Per-login, per-schedule view state. Viewing a card never updates quest or reward progress.
    @Getter(lombok.AccessLevel.NONE) private volatile Map<Integer, Integer> viewedPhotos = Map.of();

    static {
        activityConfigItemMap = new HashMap<>();
        scheduleActivityConfigMap = new HashMap<>();
    }

    public static void loadActivityConfigData() {
        // scan activity type handler and watcher type
        var activityHandlerTypeMap = new HashMap<ActivityType, ConstructorAccess<?>>();
        var activityWatcherTypeMap = new HashMap<WatcherTriggerType, ConstructorAccess<?>>();
        Grasscutter.reflector
                .getSubTypesOf(ActivityHandler.class)
                .forEach(
                        item -> {
                            var typeName = item.getAnnotation(GameActivity.class);
                            activityHandlerTypeMap.put(typeName.value(), ConstructorAccess.get(item));
                        });
        Grasscutter.reflector
                .getSubTypesOf(ActivityWatcher.class)
                .forEach(
                        item -> {
                            var typeName = item.getAnnotation(ActivityWatcherType.class);
                            activityWatcherTypeMap.put(typeName.value(), ConstructorAccess.get(item));
                        });

        try {
            DataLoader.loadList("ActivityConfig.json", ActivityConfigItem.class)
                    .forEach(
                            item -> {
                                item.onLoad();
                                var activityData = GameData.getActivityDataMap().get(item.getActivityId());
                                if (activityData == null) {
                                    Grasscutter.getLogger().warn("activity {} not exist.", item.getActivityId());
                                    return;
                                }
                                var activityHandlerType =
                                        activityHandlerTypeMap.get(
                                                ActivityType.getTypeByName(activityData.getActivityType()));
                                ActivityHandler activityHandler;

                                if (activityHandlerType != null) {
                                    activityHandler = (ActivityHandler) activityHandlerType.newInstance();
                                } else {
                                    activityHandler = new DefaultActivityHandler();
                                }
                                activityHandler.setActivityConfigItem(item);
                                activityHandler.initWatchers(activityWatcherTypeMap);
                                item.setActivityHandler(activityHandler);

                                activityConfigItemMap.putIfAbsent(item.getActivityId(), item);
                                scheduleActivityConfigMap.putIfAbsent(item.getScheduleId(), item);
                            });

            Grasscutter.getLogger().debug("Enable {} activities.", activityConfigItemMap.size());
        } catch (Exception e) {
            Grasscutter.getLogger().warn("Unable to load activities config.", e);
        }
    }

    public ActivityManager(Player player) {
        super(player);

        playerActivityDataMap = new ConcurrentHashMap<>();
        // load data for player
        activityConfigItemMap
                .values()
                .forEach(
                        item -> {
                            var data = PlayerActivityData.getByPlayer(player, item.getActivityId());
                            if (data == null) {
                                data = item.getActivityHandler().initPlayerActivityData(player);
                                data.save();
                            }
                            data.setPlayer(player);
                            data.setActivityHandler(item.getActivityHandler());
                            playerActivityDataMap.put(item.getActivityId(), data);
                        });

        player.sendPacket(new PacketActivityScheduleInfoNotify(activityConfigItemMap.values()));

        conditionExecutor =
                new BasicActivityConditionExecutor(
                        activityConfigItemMap,
                        GameData.getActivityCondExcelConfigDataMap(),
                        PlayerActivityDataMappingBuilder.buildPlayerActivityDataByActivityCondId(
                                playerActivityDataMap),
                        AllActivityConditionBuilder.buildActivityConditions());
        sendActivityNavigation();
    }

    public int getCurrentScheduleId() {
        var config = activityConfigItemMap.get(2032);
        return config == null ? 0 : config.getScheduleId();
    }

    private ActivityConfigItem getOpenFairyTalesConfig() {
        if (!playerActivityDataMap.containsKey(2032) || !isActivityActive(2032) || !isActivityOpen(2032))
            return null;
        return activityConfigItemMap.get(2032);
    }

    /** Scene 100 entrances and their map markers use the same schedule and unlock days. */
    public List<ActivityDetails48.CurrentLevel> getOpenCurrentLevels() {
        return ActivityDetails48.openCurrentLevels(getOpenFairyTalesConfig());
    }

    public List<ActivityDetails48.GiftBox> getOpenGiftBoxes() {
        return ActivityDetails48.openGiftBoxes(getOpenFairyTalesConfig());
    }

    public int openPhotoSchedule(PhotographActivity48.Spot spot) {
        var config = activityConfigItemMap.get(5201);
        if (config == null || config.getScheduleId() <= 0 || !playerActivityDataMap.containsKey(5201)
                || !isActivityActive(5201) || !isActivityOpen(5201)
                || !meetsCondition(5201000 + spot.openDay())) return 0;
        return config.getScheduleId();
    }

    boolean hasViewedPhoto(int schedule, int id) {
        var views = viewedPhotos;
        return views != null && Objects.equals(views.get(id), schedule);
    }

    public boolean viewPhoto(int id) {
        var spot = PhotographActivity48.spots().stream().filter(row -> row.id() == id).findFirst().orElse(null);
        if (spot == null) return false;
        int schedule = openPhotoSchedule(spot);
        if (schedule == 0) return false;
        synchronized (this) {
            if (hasViewedPhoto(schedule, id)) return true;
            var views = viewedPhotos == null ? new HashMap<Integer, Integer>() : new HashMap<>(viewedPhotos);
            views.put(id, schedule);
            viewedPhotos = Map.copyOf(views);
        }
        // The client can open a cached page without requesting the activity again after scene load.
        sendActivityNavigation();
        player.sendPacket(new PacketActivityInfoNotify(getInfoProtoByActivityId(5201)));
        Grasscutter.getLogger().info("[Photograph] view pos={} bundle={} scene={}",
                id, spot.marker().getBundleId(), spot.marker().getSceneId());
        return true;
    }

    /** GroupLinkAllNotify replaces the map cache. Always publish both events together. */
    public final void sendActivityNavigation() {
        var bundles = new ArrayList<GroupLinkBundle>();
        PhotographActivity48.appendNavigation(this, bundles);
        ActivityDetails48.appendFairyTalesNavigation(getOpenFairyTalesConfig(), bundles);
        // Clear a previous snapshot once when its last stage closes.
        if (bundles.isEmpty() && !navigationPublished) return;
        player.sendPacket(new PacketGroupLinkAllNotify(bundles));
        navigationPublished = !bundles.isEmpty();
    }

    /** trigger activity watcher */
    public void triggerWatcher(WatcherTriggerType watcherTriggerType, String... params) {
        var watchers =
                activityConfigItemMap.values().stream()
                        .map(ActivityConfigItem::getActivityHandler)
                        .filter(Objects::nonNull)
                        .map(ActivityHandler::getWatchersMap)
                        .map(map -> map.get(watcherTriggerType))
                        .filter(Objects::nonNull)
                        .flatMap(Collection::stream)
                        .toList();

        watchers.forEach(
                watcher ->
                        watcher.trigger(
                                playerActivityDataMap.get(
                                        watcher.getActivityHandler().getActivityConfigItem().getActivityId()),
                                params));
    }

    public boolean isActivityActive(int activityId) {
        var activityConfig = activityConfigItemMap.get(activityId);
        if (activityConfig == null) {
            return false;
        }

        var now = new Date();
        return now.after(activityConfig.getBeginTime()) && now.before(activityConfig.getEndTime());
    }

    public Collection<ActivityConfigItem> getActivityConfigs() {
        return List.copyOf(activityConfigItemMap.values());
    }

    public boolean hasActivityEnded(int activityId) {
        var activityConfig = activityConfigItemMap.get(activityId);
        if (activityConfig == null) {
            return true;
        }

        return new Date().after(activityConfig.getEndTime());
    }

    public boolean isActivityOpen(int activityId) {
        var activityConfig = activityConfigItemMap.get(activityId);
        if (activityConfig == null) {
            return false;
        }

        var now = new Date();
        return now.after(activityConfig.getOpenTime()) && now.before(activityConfig.getCloseTime());
    }

    public int getOpenDay(int activityId) {
        var activityConfig = activityConfigItemMap.get(activityId);
        if (activityConfig == null) {
            return 0;
        }

        var now = new Date();
        return (int)
                        TimeUnit.DAYS.convert(
                                now.getTime() - activityConfig.getOpenTime().getTime(), TimeUnit.MILLISECONDS)
                + 1;
    }

    public boolean isActivityClosed(int activityId) {
        var activityConfig = activityConfigItemMap.get(activityId);
        if (activityConfig == null) {
            return false;
        }

        var now = new Date();
        return now.after(activityConfig.getCloseTime());
    }

    public boolean meetsCondition(int activityCondId) {
        return conditionExecutor.meetsCondition(activityCondId);
    }

    public void triggerActivityConditions() {
        activityConfigItemMap.forEach((k, v) -> v.getActivityHandler().triggerCondEvents(player));
    }

    /** Refresh availability when a real prerequisite changes, including while its page is open. */
    public void onQuestFinished(int questId) {
        activityConfigItemMap.forEach((activityId, config) -> {
            var metadata = GameData.getActivityDataMap().get((int) activityId);
            if (metadata == null || metadata.getCondGroupId() == null || !isActivityActive(activityId)) return;
            boolean affected = metadata.getCondGroupId().stream()
                    .map(id -> GameData.getActivityCondGroupMap().get((int) id))
                    .filter(Objects::nonNull).flatMap(group -> group.getCondIds().stream())
                    .map(id -> GameData.getActivityCondExcelConfigDataMap().get((int) id))
                    .filter(Objects::nonNull).flatMap(condition -> condition.getCond().stream())
                    .anyMatch(condition -> condition.getType() == ActivityConditions.NEW_ACTIVITY_COND_QUEST_FINISH
                            && condition.getParam() != null && condition.getParam().contains(questId));
            if (affected) {
                if (activityId == 5201 || activityId == 2032) sendActivityNavigation();
                player.sendPacket(new PacketActivityInfoNotify(getInfoProtoByActivityId(activityId)));
                config.getActivityHandler().triggerCondEvents(player);
            }
        });
    }

    public ActivityInfoOuterClass.ActivityInfo getInfoProtoByActivityId(int activityId) {
        var config = activityConfigItemMap.get(activityId);
        if (config == null) {
            return null;
        }
        var activityHandler = config.getActivityHandler();
        var activityData = playerActivityDataMap.get(activityId);

        return activityHandler.toProto(activityData, conditionExecutor);
    }

    public void markOpenAnimationPlayed(int activityId) {
        var config = activityConfigItemMap.get(activityId);
        var data = playerActivityDataMap.get(activityId);
        if (config == null || data == null || !isActivityActive(activityId)) {
            return;
        }
        if (data.markOpenAnimationPlayed(config.getScheduleId())) {
            getPlayer().sendPacket(new PacketActivityInfoNotify(getInfoProtoByActivityId(activityId)));
        }
    }

    public Optional<ActivityHandler> getActivityHandler(ActivityType type) {
        return activityConfigItemMap.values().stream()
                .map(ActivityConfigItem::getActivityHandler)
                .filter(x -> type == x.getClass().getAnnotation(GameActivity.class).value())
                .findFirst();
    }

    public <T extends ActivityHandler> Optional<T> getActivityHandlerAs(
            ActivityType type, Class<T> clazz) {
        return getActivityHandler(type).map(x -> (T) x);
    }

    public Optional<Integer> getActivityIdByActivityType(ActivityType type) {
        return getActivityHandler(type)
                .map(ActivityHandler::getActivityConfigItem)
                .map(ActivityConfigItem::getActivityId);
    }

    public Optional<PlayerActivityData> getPlayerActivityDataByActivityType(ActivityType type) {
        return getActivityIdByActivityType(type).map(playerActivityDataMap::get);
    }

    public Optional<ActivityInfoOuterClass.ActivityInfo> getInfoProtoByActivityType(
            ActivityType type) {
        return getActivityIdByActivityType(type).map(this::getInfoProtoByActivityId);
    }
}
