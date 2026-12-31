package emu.grasscutter.game.dailytask;

import dev.morphia.annotations.Entity;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.game.entity.EntityMonster;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.inventory.RewardGrant;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.*;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.proto.DailyTaskInfoOuterClass.DailyTaskInfo;
import emu.grasscutter.scripts.data.SceneGroup;
import emu.grasscutter.server.packet.send.*;
import emu.grasscutter.utils.FileUtils;
import java.nio.file.Files;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import lombok.Getter;

/** A persisted four-commission board. Only complete, supported combat groups are issued. */
@Getter
@Entity
public class DailyCommissionBoard {
    private long gameDay;
    private int cityId;
    private int scoreRewardId;
    private boolean scoreRewardTaken;
    private List<Task> tasks = new ArrayList<>();
    private transient boolean titlesChecked;
    private transient boolean claimingScoreReward;
    private static final Map<Integer, Optional<Position>> SUPPORTED = new ConcurrentHashMap<>();

    public static long day(Instant instant) {
        return instant.atZone(ZoneId.of("Asia/Shanghai")).minusHours(4).toLocalDate().toEpochDay();
    }

    public static boolean unlocked(Player player) {
        return player.getLevel() >= 12
                && (player.getPlayerProgress().isDailyTaskCitiesUnlocked()
                        || player.getProgressManager() != null
                                && player.getProgressManager().getOpenState(16) == 1);
    }

    /** Resolve resources without changing any shared scene/block instances. */
    public static Optional<Position> supportedPosition(DailyTaskData data) {
        if (data == null
                || !"DAILY_TASK_SCENE".equals(data.getType())
                || !"DAILY_FINISH_MONSTER_NUM".equals(data.getFinishType())
                || data.getFinishProgress() <= 0
                || data.getNewGroupVec() == null
                || data.getNewGroupVec().size() != 1) return Optional.empty();
        return SUPPORTED.computeIfAbsent(
                data.getId(),
                ignored -> {
                    int groupId = data.getNewGroupVec().get(0);
                    if (!Files.isRegularFile(
                            FileUtils.getScriptPath("Scene/3/scene3_group" + groupId + ".lua")))
                        return Optional.empty();
                    var group = SceneGroup.of(groupId).load(3);
                    if (group.init_config == null || group.suites == null || group.monsters == null)
                        return Optional.empty();
                    var suite = group.getSuiteByIndex(group.init_config.suite);
                    // Multi-wave/challenge commissions need additional lifecycle handling; don't issue
                    // a board containing tasks this server cannot finish.
                    if (suite == null
                            || suite.monsters.size() != data.getFinishProgress()
                            || !group.monsters.keySet().containsAll(suite.monsters)) return Optional.empty();
                    var monster = group.monsters.get(suite.monsters.get(0));
                    return monster == null || monster.pos == null
                            ? Optional.empty()
                            : Optional.of(monster.pos.clone());
                });
    }

    public synchronized boolean ensure(Player player, Instant now) {
        long today = day(now);
        if (!unlocked(player)) return false;
        boolean repair = gameDay == today;
        if (repair && (titlesChecked || scoreRewardTaken || getTasks().size() != 4)) return false;

        var next = repair ? new ArrayList<>(tasks) : new ArrayList<Task>(Collections.nCopies(4, null));
        var titles = new HashSet<String>();
        var groups = new HashSet<Integer>();
        if (repair) {
            // Only an untouched duplicate may be replaced. Keep the original slots and receipts.
            if (!clearIdleDuplicates(next, titles)) {
                titlesChecked = true;
                return false;
            }
            for (var task : next) if (task != null) groups.add(task.groupId);
        }

        var level =
                GameData.getDailyTaskLevelDataMap().values().stream()
                        .filter(
                                d ->
                                        repair
                                                ? d.getScorePreviewRewardId() == scoreRewardId
                                                : d.getMinPlayerLevel() <= player.getLevel()
                                                        && d.getMaxPlayerLevel() >= player.getLevel())
                        .findFirst()
                        .orElse(null);
        if (level == null || !hasReward(level.getScorePreviewRewardId())) return false;

        var pool = new ArrayList<DailyTaskData>();
        for (var data : GameData.getDailyTaskDataMap().values()) {
            if (data.getCityId() >= 1
                    && data.getCityId() <= 5
                    && data.getCenterPosition() != null
                    && !data.getCenterPosition().isBlank()
                    && data.getTargetTextMapHash() != 0
                    && reward(data, level) > 0
                    && supportedPosition(data).isPresent()
                    && !data.getTitle().isBlank()) pool.add(data);
        }
        if (pool.size() < 4) return false;
        var cities = pool.stream().map(DailyTaskData::getCityId).distinct().sorted().toList();
        var random = new Random(player.getUid() * 31L + today);
        int preferred = repair ? cityId : player.getPlayerProgress().getDailyTaskFilterCity();
        int selected =
                repair || cities.contains(preferred)
                        ? preferred
                        : cities.get(random.nextInt(cities.size()));
        pool.sort(Comparator.comparingInt(DailyTaskData::getId));
        Collections.shuffle(pool, random);
        // Some regions have many spawn groups but fewer than four distinct playable titles.
        // Stable sorting keeps the daily shuffle within each priority.
        pool.sort(Comparator.comparing(d -> d.getCityId() != selected));
        for (var data : pool) {
            int groupId = data.getNewGroupVec().get(0);
            if (groups.contains(groupId) || !titles.add(data.getTitle())) continue;
            groups.add(groupId);
            next.set(
                    next.indexOf(null),
                    new Task(data.getId(), groupId, reward(data, level), data.getFinishProgress()));
            if (!next.contains(null)) break;
        }
        if (next.contains(null)) return false;
        tasks = next;
        titlesChecked = true;
        if (!repair) {
            cityId = selected;
            scoreRewardId = level.getScorePreviewRewardId();
            scoreRewardTaken = false;
            gameDay = today;
        }
        player.save();
        return true;
    }

    private static boolean clearIdleDuplicates(List<Task> next, Set<String> titles) {
        for (var task : next) {
            if (task == null) return false;
            var data = GameData.getDailyTaskDataMap().get(task.taskId);
            if (data == null || data.getTitle().isBlank()) return false;
            if (task.hasProgress()) titles.add(data.getTitle());
        }
        for (int i = 0; i < next.size(); i++) {
            var task = next.get(i);
            if (!task.hasProgress()
                    && !titles.add(GameData.getDailyTaskDataMap().get(task.taskId).getTitle()))
                next.set(i, null);
        }
        return next.contains(null);
    }

    private static int reward(DailyTaskData data, DailyTaskLevelData level) {
        var rewards = GameData.getDailyTaskRewardDataMap().get(data.getTaskRewardId());
        int index = level.getId() - 1;
        if (rewards == null
                || rewards.getDropVec() == null
                || index < 0
                || index >= rewards.getDropVec().size()) return 0;
        int id = rewards.getDropVec().get(index).getPreviewRewardId();
        return hasReward(id) ? id : 0;
    }

    private static boolean hasReward(int id) {
        var reward = GameData.getRewardPreviewDataMap().get(id);
        return reward != null
                && reward.getPreviewItems() != null
                && reward.getPreviewItems().length > 0;
    }

    public int finishedCount() {
        return (int) getTasks().stream().filter(Task::isFinished).count();
    }

    public List<Task> getTasks() {
        if (tasks == null) tasks = new ArrayList<>();
        return tasks;
    }

    public synchronized void sync(Player player) {
        ensure(player, Instant.now());
        if (!unlocked(player)) return;
        // Initialize the progress-bar divisor even if resources cannot supply today's board.
        player.sendPacket(new PacketDailyTaskAttendanceNotify());
        if (gameDay != day(Instant.now())) return;
        player.sendPacket(new PacketDailyTaskDataNotify(this));
        player.sendPacket(new PacketWorldOwnerDailyTaskNotify(this));
    }

    public synchronized Set<Integer> activeGroups(Player player) {
        if (gameDay != day(Instant.now()) || player.getSceneId() != 3) return Set.of();
        var result = new HashSet<Integer>();
        for (var task : getTasks()) {
            var data = GameData.getDailyTaskDataMap().get(task.taskId);
            if (!task.finished
                    && supportedPosition(data)
                            .filter(p -> p.computeDistance(player.getPosition()) <= 180)
                            .isPresent()) result.add(task.groupId);
        }
        return result;
    }

    public synchronized boolean ownsGroup(int group) {
        return gameDay == day(Instant.now())
                && getTasks().stream().anyMatch(t -> !t.finished && t.groupId == group);
    }

    public synchronized void monsterDied(Player owner, EntityMonster monster) {
        if (monster.getScene().getId() != 3
                || gameDay != day(Instant.now())
                || monster.getMetaMonster() == null
                || monster.getPosition().computeDistance(owner.getPosition()) > 200) return;
        for (var task : getTasks()) {
            if (task.finished || task.groupId != monster.getGroupId()) continue;
            if (task.killedConfigs == null) task.killedConfigs = new HashSet<>();
            if (!task.killedConfigs.add(monster.getConfigId())) continue;
            task.progress = Math.min(task.finishProgress, task.killedConfigs.size());
            task.finished = task.progress >= task.finishProgress;
            owner.save();
            owner.sendPacket(new PacketDailyTaskProgressNotify(task));
            if (task.finished) {
                grant(owner, task.rewardId, ActionReason.DailyTaskHost);
                owner.getBattlePassManager().triggerMission(WatcherTriggerType.TRIGGER_DAILY_TASK, 0, 1);
                owner.setProperty(
                        PlayerProperty.PROP_PLAYER_LEGENDARY_DAILY_TASK_NUM,
                        Math.min(
                                8, owner.getProperty(PlayerProperty.PROP_PLAYER_LEGENDARY_DAILY_TASK_NUM) + 1));
                owner.save();
                sync(owner);
            }
        }
    }

    public synchronized boolean claimScoreReward(Player player) {
        ensure(player, Instant.now());
        if (!unlocked(player)
                || gameDay != day(Instant.now())
                || finishedCount() != 4
                || scoreRewardTaken
                || claimingScoreReward
                || !hasReward(scoreRewardId)) return false;

        // The saved preview fixes the day's tier even if the player leveled up. Its zero-count
        // chest is a display placeholder. The score drop rolls the actual ascension material.
        int dropId =
                GameData.getDailyTaskLevelDataMap().values().stream()
                        .filter(level -> level.getScorePreviewRewardId() == scoreRewardId)
                        .mapToInt(DailyTaskLevelData::getScoreDropId)
                        .findFirst()
                        .orElse(0);
        if (dropId <= 0) return false;
        var items = player.getServer().getDropSystem().rollRewardDrop(dropId);

        // Inventory callbacks may re-enter the claim on the same thread.
        claimingScoreReward = true;
        try {
            if (!RewardGrant.tryGrant(player.getInventory(), items, ActionReason.DailyTaskScore)) return false;
            scoreRewardTaken = true;
            player.save();
        } finally {
            claimingScoreReward = false;
        }
        sync(player);
        return true;
    }

    public synchronized boolean isScoreRewardTakenToday() {
        return scoreRewardTaken && gameDay == day(Instant.now());
    }

    private static void grant(Player player, int rewardId, ActionReason reason) {
        var reward = GameData.getRewardPreviewDataMap().get(rewardId);
        if (reward == null || reward.getPreviewItems() == null) return;
        var items = new ArrayList<GameItem>();
        for (var item : reward.getPreviewItems()) {
            // The preview can include display-only placeholders.
            if (item.getCount() <= 0) continue;
            if (!RewardGrant.append(items, item.getId(), item.getCount())) {
                emu.grasscutter.Grasscutter.getLogger().warn("Invalid commission reward {}", rewardId);
                return;
            }
        }
        RewardGrant.deliverCompletion(player, items, reason);
    }

    @Getter
    @Entity
    public static class Task {
        private int taskId;
        private int groupId;
        private int rewardId;
        private int finishProgress;
        private int progress;
        private boolean finished;
        private Set<Integer> killedConfigs = new HashSet<>();

        public Task() {}

        public Task(int task, int group, int reward, int finish) {
            taskId = task;
            groupId = group;
            rewardId = reward;
            finishProgress = finish;
        }

        private boolean hasProgress() {
            return finished || progress > 0 || killedConfigs != null && !killedConfigs.isEmpty();
        }

        public DailyTaskInfo toProto() {
            return DailyTaskInfo.newBuilder()
                    .setDailyTaskId(taskId)
                    .setRewardId(rewardId)
                    .setFinishProgress(finishProgress)
                    .setProgress(progress)
                    .setIsFinished(finished)
                    .build();
        }
    }
}
