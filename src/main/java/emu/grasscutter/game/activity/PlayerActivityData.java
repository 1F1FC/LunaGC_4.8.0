package emu.grasscutter.game.activity;

import dev.morphia.annotations.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.common.ItemParamData;
import emu.grasscutter.data.excels.activity.ActivityWatcherData;
import emu.grasscutter.database.DatabaseHelper;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.proto.ActivityWatcherInfoOuterClass;
import emu.grasscutter.server.packet.send.PacketActivityUpdateWatcherNotify;
import emu.grasscutter.utils.JsonUtils;
import java.util.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Entity("activities")
@Data
@FieldDefaults(level = AccessLevel.PRIVATE)
@Builder(builderMethodName = "of")
public class PlayerActivityData {
    @Id String id;
    int uid;
    int activityId;
    Map<Integer, WatcherInfo> watcherInfoMap;
    /** the detail data of each type of activity (Json format) */
    String detail;

    /** The schedule whose opening animation / new-activity hint has been viewed. */
    int openAnimationPlayedScheduleId;

    int fairyTalesCurrentScheduleId;
    Map<Integer, Integer> fairyTalesCurrentScores;
    int fairyTalesScheduleId;
    Map<Integer, FairyTalesHatRecord> fairyTalesHatRecords;
    int fairyTalesRewardScheduleId;
    Map<Integer, Integer> fairyTalesCoins;
    int fairyTalesToyScheduleId;
    Map<Integer, Integer> fairyTalesToyWishes;
    int fairyTalesDrawScheduleId;
    Map<Integer, Integer> fairyTalesDrawsByArea;
    Set<Integer> fairyTalesDrawnToys;
    int fairyTalesShelfScheduleId;
    Map<Integer, byte[]> fairyTalesShelves;
    int birdBallScheduleId;
    Map<Integer, Integer> birdBallScores;
    Map<Integer, Integer> birdBallStatistics;
    Set<Integer> birdBallGoalIds;
    int birdBallRewardScheduleId;
    Set<Integer> birdBallClaimedRewardIds;

    @Transient Player player;
    @Transient ActivityHandler activityHandler;

    public static PlayerActivityData getByPlayer(Player player, int activityId) {
        return DatabaseHelper.getPlayerActivityData(player.getUid(), activityId);
    }

    public void save() {
        DatabaseHelper.savePlayerActivityData(this);
    }

    public boolean hasPlayedOpenAnimation(int scheduleId) {
        return scheduleId > 0 && openAnimationPlayedScheduleId == scheduleId;
    }

    public synchronized boolean markOpenAnimationPlayed(int scheduleId) {
        if (scheduleId <= 0 || hasPlayedOpenAnimation(scheduleId)) {
            return false;
        }
        openAnimationPlayedScheduleId = scheduleId;
        save();
        return true;
    }

    public synchronized Map<Integer, FairyTalesHatRecord> getFairyTalesHatRecords(int scheduleId) {
        return fairyTalesScheduleId == scheduleId && fairyTalesHatRecords != null
                ? Map.copyOf(fairyTalesHatRecords) : Map.of();
    }

    /** Toy requests are isolated by activity schedule, like scores and event currency. */
    public synchronized Map<Integer, Integer> getFairyTalesToyWishes(int scheduleId) {
        return fairyTalesToyScheduleId == scheduleId && fairyTalesToyWishes != null
                ? Map.copyOf(fairyTalesToyWishes) : Map.of();
    }

    public synchronized void setFairyTalesToyWishes(int scheduleId, Map<Integer, Integer> wishes) {
        fairyTalesToyScheduleId = scheduleId;
        fairyTalesToyWishes = new HashMap<>(wishes);
        save();
    }

    public synchronized byte[] getFairyTalesShelf(int schedule, int area) {
        if (schedule != fairyTalesShelfScheduleId || fairyTalesShelves == null) return null;
        var layout = fairyTalesShelves.get(area);
        return layout == null ? null : layout.clone();
    }

    public synchronized boolean resetExpiredShelves(int schedule) {
        if (schedule <= 0 || fairyTalesShelfScheduleId == 0 || fairyTalesShelfScheduleId == schedule)
            return false;
        fairyTalesShelves = null;
        fairyTalesShelfScheduleId = 0;
        if (watcherInfoMap != null) {
            for (int id : List.of(12032303, 12032306, 12032309)) {
                var watcher = watcherInfoMap.get(id);
                if (watcher == null) continue;
                watcher.setCurProgress(0);
                watcher.setTakenReward(false);
            }
        }
        return true;
    }

    // Keep the best simultaneous occupancy. Rearranging one figurine cannot fill eight slots.
    synchronized WatcherInfo recordShelf(int schedule, int area, byte[] layout, int count) {
        resetExpiredShelves(schedule);
        fairyTalesShelfScheduleId = schedule;
        if (fairyTalesShelves == null) fairyTalesShelves = new HashMap<>();
        fairyTalesShelves.put(area, layout.clone());
        int id = 12032303 + (area - 1) * 3;
        var metadata = GameData.getActivityWatcherDataMap().get(id);
        WatcherInfo changed = null;
        if (metadata != null && metadata.getProgress() > 0 && metadata.getTriggerConfig() != null
                && "TRIGGER_FAIRY_TALES_AREA_PLACE_TOY_CNT_REACH".equals(metadata.getTriggerConfig().getTriggerType())
                && count > 0) {
            if (watcherInfoMap == null) watcherInfoMap = new HashMap<>();
            var watcher = watcherInfoMap.computeIfAbsent(id, key -> WatcherInfo.of().watcherId(key).build());
            int progress = Math.min(count, metadata.getProgress());
            if (progress > watcher.getCurProgress()) {
                watcher.setTotalProgress(metadata.getProgress());
                watcher.setCurProgress(progress);
                changed = watcher;
            }
        }
        save();
        return changed;
    }

    // Draw history is independent of gifts, wishes and the current furniture inventory.
    public synchronized Map<Integer, Integer> getFairyTalesDraws(int scheduleId) {
        return scheduleId > 0 && scheduleId == fairyTalesDrawScheduleId && fairyTalesDrawsByArea != null
                ? Map.copyOf(fairyTalesDrawsByArea) : Map.of();
    }

    public synchronized Set<Integer> getFairyTalesDrawnToys(int scheduleId) {
        return scheduleId > 0 && scheduleId == fairyTalesDrawScheduleId && fairyTalesDrawnToys != null
                ? Set.copyOf(fairyTalesDrawnToys) : Set.of();
    }

    /** Called with this activity locked, after validating the whole furniture grant. */
    synchronized List<WatcherInfo> recordToyDraw(int schedule, int area, List<Integer> ids, int cost) {
        var draws = new HashMap<>(getFairyTalesDraws(schedule));
        var toys = new HashSet<>(getFairyTalesDrawnToys(schedule));
        draws.merge(area, ids.size(), Integer::sum);
        toys.addAll(ids);
        var changed = updateToyObjectives(draws, fairyTalesDrawScheduleId != 0 && fairyTalesDrawScheduleId != schedule);
        fairyTalesDrawScheduleId = schedule;
        fairyTalesDrawsByArea = draws;
        fairyTalesDrawnToys = toys;
        addFairyTalesCoins(schedule, FairyTalesToyDraw48.COIN, -cost);
        save();
        return changed;
    }

    public synchronized boolean synchronizeToyObjectives(int schedule) {
        if (activityId != 2032 || schedule <= 0 || fairyTalesDrawScheduleId == 0) return false;
        if (schedule != fairyTalesDrawScheduleId) {
            updateToyObjectives(Map.of(), true);
            fairyTalesDrawScheduleId = schedule;
            fairyTalesDrawsByArea = null;
            fairyTalesDrawnToys = null;
            return true;
        }
        return !updateToyObjectives(getFairyTalesDraws(schedule), false).isEmpty();
    }

    private List<WatcherInfo> updateToyObjectives(Map<Integer, Integer> draws, boolean rollover) {
        var changed = new ArrayList<WatcherInfo>();
        int total = draws.values().stream().mapToInt(Integer::intValue).sum();
        for (int id : FairyTalesToyDraw48.OBJECTIVES) {
            var metadata = GameData.getActivityWatcherDataMap().get(id);
            if (metadata == null || metadata.getTriggerConfig() == null || metadata.getProgress() <= 0) continue;
            var trigger = metadata.getTriggerConfig();
            int progress;
            if ("TRIGGER_FAIRY_TALES_TOTAL_LOTTER_CNT_REACH".equals(trigger.getTriggerType())) {
                progress = total;
            } else if ("TRIGGER_FAIRY_TALES_AREA_LOTTER_CNT_REACH".equals(trigger.getTriggerType())) {
                var params = trigger.getParamList();
                if (params == null || params.isEmpty()) continue;
                try {
                    progress = draws.getOrDefault(Integer.parseInt(params.get(0)), 0);
                } catch (NumberFormatException invalid) { continue; }
            } else continue;
            int target = metadata.getProgress();
            progress = Math.min(progress, target);
            var watcher = watcherInfoMap == null ? null : watcherInfoMap.get(id);
            if (watcher == null) {
                if (progress == 0) continue;
                if (watcherInfoMap == null) watcherInfoMap = new HashMap<>();
                watcher = WatcherInfo.of().watcherId(id).build();
                watcherInfoMap.put(id, watcher);
            }
            if (watcher.getCurProgress() != progress || watcher.getTotalProgress() != target
                    || (rollover && watcher.isTakenReward())) {
                watcher.setCurProgress(progress);
                watcher.setTotalProgress(target);
                if (rollover) watcher.setTakenReward(false);
                changed.add(watcher);
            }
        }
        return changed;
    }

    public synchronized Map<Integer, Integer> getBirdBallScores(int scheduleId) {
        return birdBallScheduleId == scheduleId && birdBallScores != null
                ? Map.copyOf(birdBallScores) : Map.of();
    }

    public synchronized boolean recordBirdBallResult(int scheduleId, int levelId, int score) {
        return recordBirdBallResult(scheduleId, levelId, score, 0, false, Set.of());
    }

    public synchronized Map<Integer, Integer> getBirdBallStatistics(int scheduleId) {
        return birdBallScheduleId == scheduleId && birdBallStatistics != null
                ? Map.copyOf(birdBallStatistics) : Map.of();
    }

    public synchronized Set<Integer> getBirdBallGoalIds(int scheduleId) {
        return birdBallScheduleId == scheduleId && birdBallGoalIds != null
                ? Set.copyOf(birdBallGoalIds) : Set.of();
    }

    public synchronized Set<Integer> getBirdBallClaimedRewards(int scheduleId) {
        return birdBallRewardScheduleId == scheduleId && birdBallClaimedRewardIds != null
                ? Set.copyOf(birdBallClaimedRewardIds) : Set.of();
    }

    public synchronized void markBirdBallRewardsClaimed(int scheduleId, Collection<Integer> ids) {
        if (birdBallRewardScheduleId != scheduleId || birdBallClaimedRewardIds == null) {
            birdBallRewardScheduleId = scheduleId;
            birdBallClaimedRewardIds = new HashSet<>();
        }
        if (birdBallClaimedRewardIds.addAll(ids)) save();
    }

    /** Save the submitted score, kickout statistic and attained Exhibition goals together. */
    public synchronized boolean recordBirdBallResult(int scheduleId, int levelId, int score,
            int statistic, boolean kickout, Set<Integer> reachedGoals) {
        if (birdBallScheduleId != scheduleId || birdBallScores == null) {
            birdBallScheduleId = scheduleId;
            birdBallScores = new HashMap<>();
            birdBallStatistics = new HashMap<>();
            birdBallGoalIds = new HashSet<>();
        }
        // v45 records only had raw scores. A missing kickout statistic must not
        // be inferred from that score, because they describe different values.
        if (birdBallStatistics == null) birdBallStatistics = new HashMap<>();
        if (birdBallGoalIds == null) birdBallGoalIds = new HashSet<>();
        var previous = birdBallScores.get(levelId);
        var previousStatistic = birdBallStatistics.get(levelId);
        boolean newRecord = kickout ? statistic > (previousStatistic == null ? 0 : previousStatistic)
                : score > (previous == null ? 0 : previous);
        boolean changed = false;
        if (previous == null || score > previous) {
            birdBallScores.put(levelId, score);
            changed = true;
        }
        if (previousStatistic == null || statistic > previousStatistic) {
            birdBallStatistics.put(levelId, statistic);
            changed = true;
        }
        if (birdBallGoalIds.addAll(reachedGoals)) changed = true;
        if (changed) save();
        return newRecord;
    }

    public synchronized Map<Integer, Integer> getFairyTalesCurrentScores(int scheduleId) {
        return scheduleId > 0 && scheduleId == fairyTalesCurrentScheduleId && fairyTalesCurrentScores != null
                ? Map.copyOf(fairyTalesCurrentScores) : Map.of();
    }

    /** A stored zero is a completed flight. Abandoned runs never get a record. */
    public synchronized boolean recordCurrentResult(int scheduleId, int levelId, int score) {
        if (activityId != 2032 || scheduleId <= 0 || levelId < 1 || levelId > 3 || score < 0)
            throw new IllegalArgumentException("Invalid Boreal Flurry result");
        if (fairyTalesCurrentScheduleId != scheduleId || fairyTalesCurrentScores == null) {
            fairyTalesCurrentScores = new HashMap<>();
        }
        var previous = fairyTalesCurrentScores.get(levelId);
        if (previous != null && score <= previous) return false;
        fairyTalesCurrentScores.put(levelId, score);
        // Sync before replacing the schedule so old objective claims reset only on rollover.
        syncCurrentObjectives(scheduleId, fairyTalesCurrentScores);
        fairyTalesCurrentScheduleId = scheduleId;
        save();
        return score > 0;
    }

    public synchronized boolean synchronizeCurrentObjectives(int scheduleId) {
        if (fairyTalesCurrentScheduleId == 0 || activityId != 2032 || scheduleId <= 0) return false;
        if (fairyTalesCurrentScheduleId != scheduleId) {
            syncCurrentObjectives(scheduleId, Map.of());
            fairyTalesCurrentScheduleId = scheduleId;
            fairyTalesCurrentScores = null;
            return true;
        }
        return syncCurrentObjectives(scheduleId, getFairyTalesCurrentScores(scheduleId));
    }

    private boolean syncCurrentObjectives(int scheduleId, Map<Integer, Integer> scores) {
        boolean changed = false;
        boolean rollover = fairyTalesCurrentScheduleId != 0 && fairyTalesCurrentScheduleId != scheduleId;
        for (int id = 12032101; id <= 12032109; id++) {
            var watcher = watcherInfoMap == null ? null : watcherInfoMap.get(id);
            if (rollover && watcher != null) {
                watcher.setCurProgress(0);
                watcher.setTakenReward(false);
            }
            var metadata = GameData.getActivityWatcherDataMap().get(id);
            if (metadata == null || metadata.getTriggerConfig() == null || metadata.getProgress() <= 0) continue;
            var trigger = metadata.getTriggerConfig();
            var params = trigger.getParamList();
            if (params == null || params.isEmpty()) continue;
            try {
                var score = scores.get(Integer.parseInt(params.get(0)));
                if (score == null) continue;
                boolean completed = "TRIGGER_FAIRY_TALES_CURRENT_FINISH_LEVEL".equals(trigger.getTriggerType());
                boolean reached = "TRIGGER_FAIRY_TALES_CURRENT_SCORE_REACH".equals(trigger.getTriggerType())
                        && params.size() >= 2 && score >= Integer.parseInt(params.get(1));
                if (!completed && !reached) continue;
            } catch (NumberFormatException invalid) {
                continue;
            }
            // Old saves may predate these watchers. Restore only earned entries and
            // keep any existing claims, including those from other games in 2032.
            int total = metadata.getProgress();
            if (watcher == null) {
                watcher = WatcherInfo.of().watcherId(id).build();
                if (watcherInfoMap == null) watcherInfoMap = new HashMap<>();
                watcherInfoMap.put(id, watcher);
            }
            if (watcher.getCurProgress() != total || watcher.getTotalProgress() != total) {
                watcher.setTotalProgress(total);
                watcher.setCurProgress(total);
                changed = true;
            }
        }
        return changed;
    }

    public synchronized boolean recordFairyTalesHatResult(int scheduleId, int levelId, int score) {
        if (fairyTalesScheduleId != scheduleId || fairyTalesHatRecords == null) {
            fairyTalesScheduleId = scheduleId;
            fairyTalesHatRecords = new HashMap<>();
        }
        var previous = fairyTalesHatRecords.get(levelId);
        boolean newRecord = score > (previous == null ? 0 : previous.getScore());
        if (previous == null || newRecord) {
            var record = new FairyTalesHatRecord();
            record.setScore(score);
            fairyTalesHatRecords.put(levelId, record);
            synchronizeFairyTalesHatWatchers(scheduleId);
            save();
        }
        return newRecord;
    }

    /** Backfill reward objectives from v36 personal bests, without changing claimed flags. */
    public synchronized boolean synchronizeFairyTalesHatWatchers(int scheduleId) {
        if (activityId != 2032 || scheduleId <= 0 || watcherInfoMap == null
                || (fairyTalesScheduleId == 0 && fairyTalesRewardScheduleId == 0)) return false;
        boolean changed = false;
        if (fairyTalesRewardScheduleId != scheduleId) {
            // v36 has no reward-schedule field. Adopt its existing objective states
            // only for the schedule whose scores were saved.
            boolean reset = fairyTalesRewardScheduleId != 0 || fairyTalesScheduleId != scheduleId;
            for (var watcher : watcherInfoMap.values()) {
                if (hatObjective(watcher) == null) continue;
                if (reset) {
                    watcher.setCurProgress(0);
                    watcher.setTakenReward(false);
                }
            }
            fairyTalesRewardScheduleId = scheduleId;
            if (reset) fairyTalesCoins = null;
            changed = true;
        }
        var records = getFairyTalesHatRecords(scheduleId);
        for (var watcher : watcherInfoMap.values()) {
            var objective = hatObjective(watcher);
            if (objective == null) continue;
            var record = records.get(objective[0]);
            if (record == null || record.getScore() < objective[1]) continue;
            int total = watcher.getMetadata().getProgress();
            if (watcher.getTotalProgress() != total || watcher.getCurProgress() < total) {
                watcher.setTotalProgress(total);
                watcher.setCurProgress(total);
                changed = true;
            }
        }
        return changed;
    }

    private static int[] hatObjective(WatcherInfo watcher) {
        var metadata = watcher.getMetadata();
        if (metadata == null || metadata.getProgress() <= 0 || metadata.getTriggerConfig() == null
                || !"TRIGGER_FAIRY_TALES_FLYPPY_HAT_SCORE_REACH".equals(
                        metadata.getTriggerConfig().getTriggerType())) return null;
        var params = metadata.getTriggerConfig().getParamList();
        if (params == null || params.size() < 2) return null;
        try {
            int level = Integer.parseInt(params.get(0)), score = Integer.parseInt(params.get(1));
            return level >= 1 && level <= 3 && score >= 0 ? new int[]{level, score} : null;
        } catch (NumberFormatException exception) { return null; }
    }

    public synchronized Map<Integer, Integer> getFairyTalesCoins(int scheduleId) {
        return fairyTalesRewardScheduleId == scheduleId && fairyTalesCoins != null
                ? Map.copyOf(fairyTalesCoins) : Map.of();
    }

    public synchronized void addFairyTalesCoins(int scheduleId, int itemId, int count) {
        if (fairyTalesRewardScheduleId != scheduleId) {
            fairyTalesRewardScheduleId = scheduleId;
            fairyTalesCoins = null;
        }
        if (fairyTalesCoins == null) fairyTalesCoins = new HashMap<>();
        fairyTalesCoins.merge(itemId, count, Math::addExact);
    }

    @Entity
    @Data
    public static class FairyTalesHatRecord {
        int score;
    }

    public synchronized void addWatcherProgress(int watcherId) {
        var watcherInfo = watcherInfoMap.get(watcherId);
        if (watcherInfo == null) {
            return;
        }

        if (watcherInfo.curProgress >= watcherInfo.totalProgress) {
            return;
        }

        watcherInfo.curProgress++;
        getPlayer().sendPacket(new PacketActivityUpdateWatcherNotify(activityId, watcherInfo));
    }

    public synchronized List<ActivityWatcherInfoOuterClass.ActivityWatcherInfo> getAllWatcherInfoList() {
        return watcherInfoMap.values().stream().map(WatcherInfo::toProto).toList();
    }

    public void setDetail(Object detail) {
        this.detail = JsonUtils.encode(detail);
    }

    public void takeWatcherReward(int watcherId) {
        var watcher = watcherInfoMap.get(watcherId);
        if (watcher == null || watcher.getTotalProgress() <= 0 || !watcher.isFinished()
                || watcher.isTakenReward()) {
            return;
        }

        var reward =
                Optional.of(watcher)
                        .map(WatcherInfo::getMetadata)
                        .map(ActivityWatcherData::getRewardID)
                        .map(id -> GameData.getRewardDataMap().get(id.intValue()));

        if (reward.isEmpty()) {
            return;
        }

        List<GameItem> rewards = new ArrayList<>();
        for (ItemParamData param : reward.get().getRewardItemList()) {
            rewards.add(new GameItem(param.getId(), Math.max(param.getCount(), 1)));
        }

        player.getInventory().addItems(rewards, ActionReason.ActivityWatcher);
        watcher.setTakenReward(true);
        save();
    }

    @Entity
    @Data
    @FieldDefaults(level = AccessLevel.PRIVATE)
    @Builder(builderMethodName = "of")
    public static class WatcherInfo {
        int watcherId;
        int totalProgress;
        int curProgress;
        boolean isTakenReward;

        /**
         * @return True when the progress of this watcher has reached the total progress.
         */
        public boolean isFinished() {
            return this.curProgress >= this.totalProgress;
        }

        public static WatcherInfo init(ActivityWatcher watcher) {
            var watcherData = watcher.getActivityWatcherData();
            var progress = watcherData != null ? watcherData.getProgress() : 0;

            return WatcherInfo.of()
                    .watcherId(watcher.getWatcherId())
                    .totalProgress(progress)
                    .isTakenReward(false)
                    .build();
        }

        public ActivityWatcherData getMetadata() {
            return GameData.getActivityWatcherDataMap().get(watcherId);
        }

        public ActivityWatcherInfoOuterClass.ActivityWatcherInfo toProto() {
            return ActivityWatcherInfoOuterClass.ActivityWatcherInfo.newBuilder()
                    .setWatcherId(watcherId)
                    .setCurProgress(curProgress)
                    .setTotalProgress(totalProgress)
                    .setIsTakenReward(isTakenReward)
                    .build();
        }
    }
}
