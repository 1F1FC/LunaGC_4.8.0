package emu.grasscutter.game.quest;

import static emu.grasscutter.GameConstants.DEBUG;
import static emu.grasscutter.config.Configuration.*;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.binout.*;
import emu.grasscutter.data.excels.quest.QuestData;
import emu.grasscutter.database.DatabaseHelper;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.quest.enums.*;
import emu.grasscutter.net.proto.GivingRecordOuterClass.GivingRecord;
import emu.grasscutter.server.packet.send.*;
import io.netty.util.concurrent.FastThreadLocalThread;
import it.unimi.dsi.fastutil.ints.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import lombok.*;

public final class QuestManager extends BasePlayerManager {
    @Getter private final Player player;

    @Getter private volatile Int2ObjectMap<GameMainQuest> mainQuests;
    @Getter private Int2ObjectMap<int[]> acceptProgressLists;
    @Getter private final List<Integer> loggedQuests;

    private long lastHourCheck = 0;
    private long lastDayCheck = 0;

    public static final ExecutorService eventExecutor =
            new ThreadPoolExecutor(
                    4,
                    4,
                    60,
                    TimeUnit.SECONDS,
                    new LinkedBlockingDeque<>(1000),
                    FastThreadLocalThread::new,
                    new ThreadPoolExecutor.AbortPolicy());

    public static long getQuestKey(int mainQuestId) {
        QuestEncryptionKey questEncryptionKey = GameData.getMainQuestEncryptionMap().get(mainQuestId);
        return questEncryptionKey != null ? questEncryptionKey.getEncryptionKey() : 0L;
    }

    public QuestManager(Player player) {
        super(player);

        this.player = player;
        this.mainQuests = new Int2ObjectOpenHashMap<>();
        this.loggedQuests = new ArrayList<>();
        this.acceptProgressLists = new Int2ObjectOpenHashMap<>();

        if (DEBUG) {
            this.loggedQuests.addAll(
                    List.of(
                            31101, // Quest which holds talks 30902 and 30904.
                            35001, // Quest which unlocks world border and starts act 2.
                            30901, // Quest which is completed upon finishing all 3 initial dungeons.
                            30903, // Quest which is finished when re-entering scene 3. (home world)
                            30904, // Quest which unlocks the Adventurers' Guild
                            46904, // Quest which is required to be started, but not completed for 31101's talks
                            // to begin.
                            // This quest is related to obtaining your first Anemoculus.

                            35104, // Quest which is required to be finished for 46904 to begin.
                            // This quest requires 31101 not be finished.
                            // This quest should be accepted when the account is created.

                            // These quests currently have bugged triggers.
                            30700, // Quest which is responsible for unlocking Crash Course.
                            30800, // Quest which is responsible for unlocking Sparks Amongst the Pages.
                            47001,
                            47002,
                            47003,
                            47004,
                            2010103,
                            2010144, // Prologue Act 2: Chasing Shadows,
                            2012 // This is the main quest ID for Chapter 2 Act 1.
                            // Used for debugging giving items.
                            ));
        }
    }

    /** Checks if questing can be enabled. */
    public boolean isQuestingEnabled() {
        // Check if scripts are enabled.
        if (!SERVER.game.enableScriptInBigWorld) {
            Grasscutter.getLogger().warn("Questing is disabled without scripts enabled.");
            return false;
        }

        return GAME_OPTIONS.questing.enabled;
    }

    /**
     * Attempts to add the giving action.
     *
     * @param givingId The giving action ID.
     */
    public void addGiveItemAction(int givingId) throws IllegalStateException {
        var progress = this.player.getPlayerProgress();
        var givings = progress.getItemGivings();

        // Check if the action is not present.
        if (!givings.containsKey(givingId)) {
            givings.put(givingId, ItemGiveRecord.resolve(givingId));
            player.save();
        }

        this.sendGivingRecords();
    }

    /**
     * Marks a giving action as completed.
     *
     * @param givingId The giving action ID.
     */
    public void markCompleted(int givingId) {
        var progress = this.player.getPlayerProgress();
        var givings = progress.getItemGivings();

        // Check if the action is already present.
        if (!givings.containsKey(givingId)) {
            throw new IllegalStateException("Giving action " + givingId + " is not active.");
        }

        // Mark the action as finished.
        givings.get(givingId).setFinished(true);
        // Save the givings.
        player.save();

        this.sendGivingRecords();
    }

    /**
     * Attempts to remove the giving action.
     *
     * @param givingId The giving action ID.
     */
    public void removeGivingItemAction(int givingId) {
        var progress = this.player.getPlayerProgress();
        var givings = progress.getItemGivings();

        // Check if the action is already present.
        if (!givings.containsKey(givingId)) {
            throw new IllegalStateException("Giving action " + givingId + " is not active.");
        }

        // Remove the action.
        givings.remove(givingId);
        // Save the givings.
        player.save();

        this.sendGivingRecords();
    }

    /**
     * @return Serialized giving records to be used in a packet.
     */
    public Collection<GivingRecord> getGivingRecords() {
        return this.getPlayer().getPlayerProgress().getItemGivings().values().stream()
                .map(ItemGiveRecord::toProto)
                .toList();
    }

    /**
     * Attempts to start the bargain.
     *
     * @param bargainId The bargain ID.
     */
    public void startBargain(int bargainId) {
        var progress = this.player.getPlayerProgress();
        var bargains = progress.getBargains();

        // Check if the bargain is already present.
        if (bargains.containsKey(bargainId)) {
            throw new IllegalStateException("Bargain " + bargainId + " is already active.");
        }

        // Add the action.
        var bargain = BargainRecord.resolve(bargainId);
        bargains.put(bargainId, bargain);
        // Save the bargains.
        this.player.save();

        // Send the player the start packet.
        this.player.sendPacket(new PacketBargainStartNotify(bargain));
    }

    /**
     * Attempts to stop the bargain.
     *
     * @param bargainId The bargain ID.
     */
    public void stopBargain(int bargainId) {
        var progress = this.player.getPlayerProgress();
        var bargains = progress.getBargains();

        // Check if the bargain is already present.
        if (!bargains.containsKey(bargainId)) {
            throw new IllegalStateException("Bargain " + bargainId + " is not active.");
        }

        // Remove the action.
        bargains.remove(bargainId);
        // Save the bargains.
        this.player.save();

        // Send the player the stop packet.
        this.player.sendPacket(new PacketBargainTerminateNotify(bargainId));
    }

    /** Sends the giving records to the player. */
    public void sendGivingRecords() {
        // Send the record to the player.
        this.player.sendPacket(new PacketGivingRecordNotify(this.getGivingRecords()));
    }

    public void onLogin() {
        if (this.isQuestingEnabled()) {
            this.enableQuests();
            this.sendGivingRecords();
        }

        for (var quest : getActiveMainQuests()) {
            // A replay may start midway through a chapter. Going back to a normal
            // checkpoint on login can discard that step or restart its dialogue.
            // Preserve live event steps across reconnects, including time gates and story scenes.
            if (FairyTalesQuest48.supports(quest.getParentQuestId())) {
                FairyTalesQuest48.resume(quest);
            } else if (!quest.isReplaying()) {
                var rewindPos = quest.rewind();
                if (rewindPos != null) {
                    getPlayer().getPosition().set(rewindPos.get(0));
                    getPlayer().getRotation().set(rewindPos.get(1));
                }
            }
            quest.checkProgress();
        }

        if (this.player.getActivityManager() != null)
            this.player.getActivityManager().triggerActivityConditions();
    }

    public void sendSkippedChapterStarts() {
        for (var main : getActiveMainQuests()) {
            main.getActiveQuests().stream()
                    .max(Comparator.comparingInt(q -> q.getQuestData().getOrder()))
                    .ifPresent(GameQuest::sendSkippedChapterStart);
        }
    }

    public void onTick() {
        var world = this.getPlayer().getWorld();
        if (world == null) return;

        this.checkTimeVars();
        // trigger game time tick for quests
        this.queueEvent(QuestContent.QUEST_CONTENT_GAME_TIME_TICK);
    }

    private void checkTimeVars() {
        val currentDays = player.getWorld().getTotalGameTimeDays();
        val currentHours = player.getWorld().getTotalGameTimeHours();
        boolean checkDays = currentDays != lastDayCheck;
        boolean checkHours = currentHours != lastHourCheck;

        if (!checkDays && !checkHours) {
            return;
        }

        this.lastDayCheck = currentDays;
        this.lastHourCheck = currentHours;

        Set<Integer> timers;
        synchronized (this) {
            timers = Set.copyOf(player.getActiveQuestTimers());
        }
        timers.forEach(
                        mainQuestId -> {
                            if (checkHours) {
                                this.queueEvent(QuestCond.QUEST_COND_TIME_VAR_GT_EQ, mainQuestId);
                                this.queueEvent(QuestContent.QUEST_CONTENT_TIME_VAR_GT_EQ, mainQuestId);
                            }
                            if (checkDays) {
                                this.queueEvent(QuestCond.QUEST_COND_TIME_VAR_PASS_DAY, mainQuestId);
                                this.queueEvent(QuestContent.QUEST_CONTENT_TIME_VAR_PASS_DAY, mainQuestId);
                            }
                        });
    }

    private List<GameMainQuest> addMultMainQuests(Set<Integer> mainQuestIds) {
        List<GameMainQuest> newQuests = new ArrayList<>();
        for (Integer id : mainQuestIds) {
            getMainQuests().put(id.intValue(), new GameMainQuest(this.player, id));
            getMainQuestById(id).save();
            newQuests.add(getMainQuestById(id));
        }
        return newQuests;
    }

    public void enableQuests() {
        GameData.getBeginCondQuestMap()
                .keySet()
                .forEach(
                        x -> {
                            if (x.contains("QUEST_COND_STATE_NOT_EQUAL"))
                                this.triggerEvent(
                                        QuestCond.QUEST_COND_STATE_NOT_EQUAL, null, Integer.parseInt(x.substring(26)));
                            if (x.contains("QUEST_COND_STATE_EQUAL"))
                                this.triggerEvent(
                                        QuestCond.QUEST_COND_STATE_EQUAL, null, Integer.parseInt(x.substring(22)));
                        });
        this.triggerEvent(QuestCond.QUEST_COND_NONE, null, 0);
        this.triggerEvent(QuestCond.QUEST_COND_PLAYER_LEVEL_EQUAL_GREATER, null, 1);
    }

    /**
     * Returns the default value of a global variable.
     *
     * @param variable The variable ID.
     * @return The default value.
     */
    public int getGlobalVarDefault(int variable) {
        var questGlobalVarData = GameData.getQuestGlobalVarDataMap().get(variable);
        return questGlobalVarData != null ? questGlobalVarData.getDefaultValue() : 0;
    }

    /*
     * Looking through mainQuests 72201-72208 and 72174, we can infer that a questGlobalVar's default value is 0
     */
    public Integer getQuestGlobalVarValue(Integer variable) {
        return getPlayer()
                .getQuestGlobalVariables()
                .computeIfAbsent(variable, k -> this.getGlobalVarDefault(variable));
    }

    public void setQuestGlobalVarValue(int variable, int setVal) {
        var prevVal = this.getPlayer().getQuestGlobalVariables().put(variable, setVal);
        if (prevVal == null) {
            prevVal = this.getGlobalVarDefault(variable);
        }
        var newVal = this.getQuestGlobalVarValue(variable);

        Grasscutter.getLogger()
                .debug("Changed questGlobalVar {} value from {} to {}", variable, prevVal, newVal);
        this.triggerQuestGlobalVarAction(variable, setVal);
    }

    public void incQuestGlobalVarValue(int variable, int inc) {
        var prevVal = getQuestGlobalVarValue(variable);
        var newVal = getPlayer().getQuestGlobalVariables().compute(variable, (k, v) -> prevVal + inc);

        Grasscutter.getLogger()
                .debug("Incremented questGlobalVar {} value from {} to {}", variable, prevVal, newVal);
        this.triggerQuestGlobalVarAction(variable, newVal);
    }

    // In MainQuest 998, dec is passed as a positive integer
    public void decQuestGlobalVarValue(int variable, int dec) {
        var prevVal = getQuestGlobalVarValue(variable);
        this.getPlayer().getQuestGlobalVariables().put(variable, prevVal - dec);
        var newVal = getQuestGlobalVarValue(variable);

        Grasscutter.getLogger()
                .debug("Decremented questGlobalVar {} value from {} to {}", variable, prevVal, newVal);
        this.triggerQuestGlobalVarAction(variable, newVal);
    }

    public void triggerQuestGlobalVarAction(int variable, int value) {
        this.queueEvent(QuestCond.QUEST_COND_QUEST_GLOBAL_VAR_EQUAL, variable, value);
        this.queueEvent(QuestCond.QUEST_COND_QUEST_GLOBAL_VAR_GREATER, variable, value);
        this.queueEvent(QuestCond.QUEST_COND_QUEST_GLOBAL_VAR_LESS, variable, value);
        this.getPlayer().sendPacket(new PacketQuestGlobalVarNotify(getPlayer()));
    }

    public GameMainQuest getMainQuestById(int mainQuestId) {
        return getMainQuests().get(mainQuestId);
    }

    public GameMainQuest getMainQuestByTalkId(int talkId) {
        var mainQuestId = GameData.getQuestTalkMap().getOrDefault(talkId, 0);
        return getMainQuestById(mainQuestId);
    }

    public GameQuest getQuestById(int questId) {
        var questConfig = GameData.getQuestDataMap().get(questId);
        if (questConfig == null) {
            return null;
        }

        var mainQuest = getMainQuests().get(questConfig.getMainId());
        if (mainQuest == null) {
            return null;
        }

        return mainQuest.getChildQuests().get(questId);
    }

    public void forEachQuest(Consumer<GameQuest> callback) {
        for (var mainQuest : getMainQuests().values()) {
            for (var quest : mainQuest.getChildQuests().values()) {
                callback.accept(quest);
            }
        }
    }

    public void forEachMainQuest(Consumer<GameMainQuest> callback) {
        for (var mainQuest : getMainQuests().values()) {
            callback.accept(mainQuest);
        }
    }

    // TODO
    public void forEachActiveQuest(Consumer<GameQuest> callback) {
        for (var mainQuest : getMainQuests().values()) {
            for (var quest : mainQuest.getChildQuests().values()) {
                if (quest.getState() != QuestState.QUEST_STATE_FINISHED) {
                    callback.accept(quest);
                }
            }
        }
    }

    public GameMainQuest addMainQuest(QuestData questConfig) {
        var mainQuest = new GameMainQuest(getPlayer(), questConfig.getMainId());
        this.getMainQuests().put(mainQuest.getParentQuestId(), mainQuest);

        return mainQuest;
    }

    public synchronized GameQuest addQuest(int questId) {
        var data = GameData.getQuestDataMap().get(questId);
        if (data == null || !GameData.getMainQuestDataMap().containsKey(data.getMainId())) return null;
        var main = getMainQuestById(data.getMainId());
        var existing = main == null ? null : main.getChildQuestById(questId);
        if (existing != null && main.isActive()
                && existing.getState() == QuestState.QUEST_STATE_UNFINISHED) {
            // Reissuing /quest add is also useful to repair a stale client list.
            existing.sendStart();
            existing.sendSkippedChapterStart();
            return existing;
        }

        boolean replay = main != null && (!main.isActive() || main.isReplaying());
        if (replay) {
            if (existing == null) return null;
            main.beginReplay(existing);
        } else if (existing != null && existing.getState() != QuestState.QUEST_STATE_UNSTARTED) {
            existing.clearProgress(false);
        }
        var quest = addQuest(data);
        if (replay && quest != null) {
            // Replace the old terminal and downstream entries in the client's cache.
            PacketQuestListNotify.send(player);
        }
        if (quest != null) quest.sendSkippedChapterStart();
        return quest;
    }

    /** Automatic acceptance must never reopen a completed quest or repeat start actions. */
    public synchronized GameQuest addQuest(@Nonnull QuestData data) {
        var main = getMainQuestById(data.getMainId());
        if (main == null) {
            if (!GameData.getMainQuestDataMap().containsKey(data.getMainId())) return null;
            main = addMainQuest(data);
        }
        if (!main.isActive()) return null;
        var quest = main.getChildQuestById(data.getSubId());
        if (quest == null || quest.getState() != QuestState.QUEST_STATE_UNSTARTED) return null;
        quest.start();
        return quest;
    }

    public void startMainQuest(int mainQuestId) {
        var mainQuestData = GameData.getMainQuestDataMap().get(mainQuestId);

        if (mainQuestData == null) {
            return;
        }

        Arrays.stream(mainQuestData.getSubQuests())
                .min(Comparator.comparingInt(MainQuestData.SubQuestData::getOrder))
                .map(MainQuestData.SubQuestData::getSubId)
                .ifPresent(this::addQuest);
        // TODO find a better way then hardcoding to detect needed required quests
        // if (mainQuestId == 355){
        //     startMainQuest(361);
        //     startMainQuest(418);
        //     startMainQuest(423);
        //     startMainQuest(20509);
        // }
    }

    // Order each player's events without blocking a worker on other players.
    // A successor must be accepted before the same state change is checked as content.
    private CompletableFuture<Void> pendingEvents = CompletableFuture.completedFuture(null);

    /** Serialize with quest events, but do not block the game session thread on database writes. */
    public synchronized CompletableFuture<QuestBatch.Result> finishQuests(QuestBatch scope) {
        var targets = scope.targets(this);
        var result = pendingEvents.thenApplyAsync(ignored ->
                QuestBatch.finish(this, targets, DatabaseHelper::saveQuestBatch), eventExecutor);
        pendingEvents = result.handle((value, error) -> null);
        return result;
    }

    // Called under this manager's lock after a successful write. Readers see either complete map.
    void publishFinished(List<GameMainQuest> changed) {
        var updated = new Int2ObjectOpenHashMap<>(mainQuests);
        for (var main : changed) {
            updated.put(main.getParentQuestId(), main);
            player.getActiveQuestTimers().remove(main.getParentQuestId());
            for (int subId : main.getChildQuests().keySet()) acceptProgressLists.remove(subId);
        }
        mainQuests = updated;
    }

    synchronized void queueAction(Runnable action) {
        pendingEvents = pendingEvents.thenRunAsync(action, eventExecutor).exceptionally(error -> {
            Grasscutter.getLogger().warn("Quest event failed for player {}", player.getUid(), error);
            return null;
        });
    }

    public void queueEvent(QuestCond condType, int... params) {
        queueEvent(condType, "", params);
    }

    public void queueEvent(QuestContent condType, int... params) {
        queueEvent(condType, "", params);
    }

    public void queueEvent(QuestContent condType, String paramStr, int... params) {
        if (params.length > 0 && condType == QuestContent.QUEST_CONTENT_MONSTER_DIE) {
            InvestigationProgress50.record(player, "TRIGGER_MONSTER_DIE", params[0], 1);
        }
        queueAction(() -> triggerEvent(condType, paramStr, params));
    }

    public void queueEvent(QuestCond condType, String paramStr, int... params) {
        queueAction(() -> triggerEvent(condType, paramStr, params));
    }

    public void triggerEvent(QuestCond condType, String paramStr, int... params) {
        Grasscutter.getLogger().trace("Trigger Event {}, {}, {}", condType, paramStr, params);
        var potentialQuests = GameData.getQuestDataByConditions(condType, params.length == 0 ? 0 : params[0], paramStr);
        if (potentialQuests == null) {
            return;
        }

        var questSystem = getPlayer().getServer().getQuestSystem();
        var owner = getPlayer();

        potentialQuests.forEach(
                questData -> {
                    if (this.wasSubQuestStarted(questData)) {
                        return;
                    }
                    val acceptCond = questData.getAcceptCond();
                    acceptProgressLists.putIfAbsent(questData.getId(), new int[acceptCond.size()]);
                    for (int i = 0; i < acceptCond.size(); i++) {
                        val condition = acceptCond.get(i);
                        // Persistent prerequisites may already hold when this quest first
                        // becomes a candidate (e.g. level, or another quest not finished).
                        boolean persistent = switch (condition.getType()) {
                            case QUEST_COND_STATE_EQUAL, QUEST_COND_STATE_NOT_EQUAL,
                                    QUEST_COND_PLAYER_LEVEL_EQUAL_GREATER, QUEST_COND_OPEN_STATE_EQUAL,
                                    QUEST_COND_QUEST_VAR_EQUAL, QUEST_COND_QUEST_VAR_GREATER,
                                    QUEST_COND_QUEST_VAR_LESS, QUEST_COND_QUEST_GLOBAL_VAR_EQUAL,
                                    QUEST_COND_QUEST_GLOBAL_VAR_GREATER, QUEST_COND_QUEST_GLOBAL_VAR_LESS -> true;
                            default -> false;
                        };
                        if (condition.getType() == condType || persistent) {
                            boolean result =
                                    questSystem.triggerCondition(owner, questData, condition, paramStr, params);
                            acceptProgressLists.get(questData.getId())[i] = result ? 1 : 0;
                        }
                    }

                    boolean shouldAccept =
                            LogicType.calculate(
                                    questData.getAcceptCondComb(), acceptProgressLists.get(questData.getId()));
                    if (this.loggedQuests.contains(questData.getId())) {
                        Grasscutter.getLogger()
                                .debug(
                                        ">>> Quest {} will be {} as a result of event trigger {} ({}, {}).",
                                        questData.getId(),
                                        shouldAccept ? "accepted" : "not accepted",
                                        condType.name(),
                                        paramStr,
                                        Arrays.stream(params)
                                                .mapToObj(String::valueOf)
                                                .collect(Collectors.joining(", ")));
                        for (var i = 0; i < acceptCond.size(); i++) {
                            var condition = acceptCond.get(i);
                            Grasscutter.getLogger()
                                    .debug(
                                            "^ Condition {} has params {} with result {}.",
                                            condition.getType().name(),
                                            Arrays.stream(condition.getParam())
                                                    .filter(value -> value > 0)
                                                    .mapToObj(String::valueOf)
                                                    .collect(Collectors.joining(", ")),
                                            acceptProgressLists.get(questData.getId())[i] == 1 ? "success" : "failure");
                        }
                    }

                    if (shouldAccept && addQuest(questData) != null) {
                        Grasscutter.getLogger().debug("Added quest {}", questData.getSubId());
                    }
                });
    }

    public boolean wasSubQuestStarted(QuestData questData) {
        var quest = getQuestById(questData.getId());
        if (quest == null) return false;

        return quest.state != QuestState.QUEST_STATE_UNSTARTED;
    }

    public void triggerEvent(QuestContent condType, String paramStr, int... params) {
        Grasscutter.getLogger().trace("Trigger Event {}, {}, {}", condType, paramStr, params);

        List<GameMainQuest> checkMainQuests =
                this.getMainQuests().values().stream()
                        .filter(GameMainQuest::isActive)
                        .toList();
        for (GameMainQuest mainQuest : checkMainQuests) {
            mainQuest.tryFailSubQuests(condType, paramStr, params);
            mainQuest.tryFinishSubQuests(condType, paramStr, params);
        }
    }

    /** Check conditions that can already hold when the quest is accepted. */
    public void checkQuestAlreadyFulfilled(GameQuest quest) {
        queueAction(() -> {
            if (quest.getState() != QuestState.QUEST_STATE_UNFINISHED
                    || getQuestById(quest.getSubQuestId()) != quest) return;
            if (!GAME_OPTIONS.questing.enabled) {
                var talk = parallelTalk(quest);
                if (talk != null) addQuest(talk);
            }
            FairyTalesQuest48.recheck(quest);
            for (var condition : quest.getQuestData().getFinishCond()) {
                switch (condition.getType()) {
                    case QUEST_CONTENT_OBTAIN_ITEM, QUEST_CONTENT_ITEM_LESS_THAN -> {
                        // check if we already own enough of the item
                        int itemId = condition.getParam()[0];
                        queueEvent(condition.getType(), itemId, player.getInventory().getItemCountById(itemId));
                    }
                    case QUEST_CONTENT_UNLOCK_TRANS_POINT -> {
                        var scenePoints =
                                getPlayer().getUnlockedScenePoints().get(condition.getParam()[0]);
                        if (scenePoints != null && scenePoints.contains(condition.getParam()[1])) {
                            queueEvent(
                                    condition.getType(), condition.getParam()[0], condition.getParam()[1]);
                        }
                    }
                    case QUEST_CONTENT_UNLOCK_AREA -> {
                        var sceneAreas =
                                getPlayer().getUnlockedSceneAreas().get(condition.getParam()[0]);
                        if (sceneAreas != null && sceneAreas.contains(condition.getParam()[1])) {
                            queueEvent(
                                    condition.getType(), condition.getParam()[0], condition.getParam()[1]);
                        }
                    }
                    case QUEST_CONTENT_PLAYER_LEVEL_UP -> queueEvent(
                            condition.getType(), player.getLevel());
                }
            }
        });
    }

    // The sandbox export linearizes some optional event plot triggers. In 40163,
    // the hidden trigger 4016329 fails when the visible dialogue 4016305 finishes.
    // Both have to be available at the destination. Do not complete either here.
    private QuestData parallelTalk(GameQuest quest) {
        var plot = quest.getQuestData();
        if (!"QUEST_HIDDEN".equals(plot.getShowType()) || plot.getFinishCond().size() != 1
                || plot.getFailCond().size() != 1 || !plot.getFinishExec().isEmpty()) return null;
        var finish = plot.getFinishCond().get(0);
        var fail = plot.getFailCond().get(0);
        if (finish.getType() != QuestContent.QUEST_CONTENT_FINISH_PLOT
                || finish.getParam()[0] != plot.getId()
                || fail.getType() != QuestContent.QUEST_CONTENT_QUEST_STATE_EQUAL
                || fail.getParam()[1] != QuestState.QUEST_STATE_FINISHED.getValue()) return null;
        var main = GameData.getMainQuestDataMap().get(plot.getMainId());
        var talk = GameData.getQuestDataMap().get(fail.getParam()[0]);
        if (main == null || main.getType() != QuestType.EQ || talk == null
                || talk.getMainId() != plot.getMainId() || talk.getOrder() != plot.getOrder() + 1
                || !"QUEST_SHOW".equals(talk.getShowType()) || talk.getAcceptCond().size() != 1
                || talk.getFinishCond().size() != 1
                || talk.getFinishCond().get(0).getType() != QuestContent.QUEST_CONTENT_COMPLETE_TALK)
            return null;
        var accept = talk.getAcceptCond().get(0);
        return accept.getType() == QuestCond.QUEST_COND_STATE_EQUAL
                && accept.getParam()[0] == plot.getId()
                && accept.getParam()[1] == QuestState.QUEST_STATE_FINISHED.getValue() ? talk : null;
    }

    public List<QuestGroupSuite> getSceneGroupSuite(int sceneId) {
        return getMainQuests().values().stream()
                .filter(GameMainQuest::isActive)
                .map(GameMainQuest::getQuestGroupSuites)
                .filter(Objects::nonNull)
                .flatMap(Collection::stream)
                .filter(i -> i.getScene() == sceneId)
                .toList();
    }

    public void loadFromDatabase() {
        List<GameMainQuest> quests = DatabaseHelper.getAllQuests(getPlayer());

        for (GameMainQuest mainQuest : quests) {
            boolean cancelAdd = false;
            mainQuest.setOwner(this.getPlayer());

            for (GameQuest quest : mainQuest.getChildQuests().values()) {
                QuestData questConfig = GameData.getQuestDataMap().get(quest.getSubQuestId());

                if (questConfig == null) {
                    mainQuest.delete();
                    cancelAdd = true;
                    break;
                }

                quest.setMainQuest(mainQuest);
                quest.setConfig(questConfig);
            }

            if (!cancelAdd) {
                mainQuest.resumeLegacyReplay();
                this.getMainQuests().put(mainQuest.getParentQuestId(), mainQuest);
            }
        }
    }

    public List<GameMainQuest> getActiveMainQuests() {
        return getMainQuests().values().stream().filter(GameMainQuest::isActive).toList();
    }

    /**
     * Fetches dungeon IDs for quests which have a dungeon.
     *
     * @param point The associated scene point of the dungeon.
     * @return A list of dungeon IDs, or an empty list if none are found.
     */
    public List<Integer> questsForDungeon(ScenePointEntry point) {
        var pointId = point.getPointData().getId();
        // Get the active quests.
        return this.getActiveMainQuests().stream()
                // Get the sub-quests of the main quest.
                .map(GameMainQuest::getChildQuests)
                // Get the values of the sub-quests map.
                .map(Map::values)
                .map(
                        quests ->
                                quests.stream()
                                        // Get the dungeon IDs of each quest.
                                        .map(GameQuest::getDungeonIds)
                                        .map(
                                                ids ->
                                                        ids.stream()
                                                                // Find entry points which match this dungeon.
                                                                .filter(id -> id.rightInt() == pointId)
                                                                .toList())
                                        .map(
                                                ids ->
                                                        ids.stream()
                                                                // Of the remaining dungeons, find the ID of the quest dungeon.
                                                                .map(IntIntImmutablePair::leftInt)
                                                                .toList())
                                        .flatMap(Collection::stream)
                                        .toList())
                .flatMap(Collection::stream)
                .toList();
    }
}
