package emu.grasscutter.game.quest;

import static emu.grasscutter.game.quest.enums.QuestContent.*;
import static emu.grasscutter.game.quest.enums.QuestState.*;

import emu.grasscutter.data.excels.quest.QuestData;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.quest.enums.QuestCond;
import java.util.List;

/** Compatibility for the 4.8 activity's exported quest rows. */
public final class FairyTalesQuest48 {
    private FairyTalesQuest48() {}

    public static boolean supports(int parent) {
        return parent >= 40162 && parent <= 40165 || parent >= 79060 && parent <= 79082;
    }

    public static void normalize(QuestData data) {
        int id = data.getSubId();
        // The two branches after the forest residents and the cauldron lost their
        // predecessor in the Excel export. Correct only the placeholder [0, finished].
        if ((id == 4016210 || id == 4016238) && data.getAcceptCond().size() == 1) {
            var accept = data.getAcceptCond().get(0);
            if (accept.getType() == QuestCond.QUEST_COND_STATE_EQUAL
                    && java.util.Arrays.equals(accept.getParam(), new int[] {0, 3})) {
                accept.setParam(new int[] {id == 4016210 ? 4016219 : 4016234, 3});
            }
        }
        // In this export, hidden monitors have been placed in front of the very
        // objectives they watch. Start those objectives alongside the monitor.
        if (data.getAcceptCond().size() == 1) {
            var accept = data.getAcceptCond().get(0);
            if (accept.getType() == QuestCond.QUEST_COND_STATE_EQUAL) {
                switch (id) {
                    case 7906025 -> replacePredecessor(accept, 7906028, 7906002);
                    case 7906206 -> replacePredecessor(accept, 7906268, 7906205);
                    case 7906230 -> replacePredecessor(accept, 7906273, 7906229);
                    // The rollback objective is the failure branch of the clock, not its exit.
                    case 7906263 -> {
                        if (java.util.Arrays.equals(accept.getParam(), new int[] {7906260, 3}))
                            accept.setParam(new int[] {7906219, 4});
                    }
                    case 7906272 -> replacePredecessor(accept, 7906263, 7906260);
                }
            }
        }
        // This row fails on the very same state required to accept it. Keep the
        // talk available when the preceding Lua event has just fired.
        if (id == 7906002 && data.getAcceptCond().size() == 1 && data.getFailCond().size() == 1) {
            var accept = data.getAcceptCond().get(0);
            var fail = data.getFailCond().get(0);
            if (accept.getType() == QuestCond.QUEST_COND_STATE_EQUAL
                    && fail.getType() == QUEST_CONTENT_QUEST_STATE_EQUAL
                    && java.util.Arrays.equals(accept.getParam(), new int[] {7906001, 3})
                    && java.util.Arrays.equals(accept.getParam(), fail.getParam())) {
                fail.setType(null); // filtered by QuestData.onLoad
            }
        }
        // The three hidden map updates wait for milestones set by 40164.
        // Read the matching persisted step even when the global has since advanced.
        if (id >= 7908116 && id <= 7908118 && data.getFinishCond().size() == 1) {
            var cond = data.getFinishCond().get(0);
            int stage = id == 7908116 ? 1 : id == 7908117 ? 2 : 7;
            if (cond.getType() == null && java.util.Arrays.equals(cond.getParam(), new int[] {4016404, stage})) {
                cond.setType(QUEST_CONTENT_QUEST_STATE_EQUAL);
                cond.setParam(new int[] {stage == 1 ? 4016417 : stage == 2 ? 4016452 : 4016421, 3});
            }
        }
        // The frog training counter is incremented by 1 and 2 on top of a
        // nonzero initial value. Both training talks are verifiable in this save.
        if (id == 7906519 && data.getFinishCond().size() == 1) {
            var cond = data.getFinishCond().get(0);
            if (cond.getType() == null && java.util.Arrays.equals(cond.getParam(), new int[] {7906503, 3})) {
                cond.setType(QUEST_CONTENT_QUEST_STATE_EQUAL);
                cond.setParam(new int[] {7906509, 3}); // 7906512 is already the acceptance condition.
            }
        }
        if (id < 4016230 || id > 4016232) return;
        // ITEM_NUM_GREATER [item, 0] is exactly the existing one-item inventory check.
        for (var cond : data.getFinishCond()) {
            if (cond.getType() == null && java.util.Arrays.equals(cond.getParam(),
                    new int[] {121007 + id - 4016230, 0})) {
                cond.setType(QUEST_CONTENT_OBTAIN_ITEM);
                cond.setCount(1);
            }
        }
    }

    private static void replacePredecessor(QuestData.QuestAcceptCondition cond, int from, int to) {
        if (java.util.Arrays.equals(cond.getParam(), new int[] {from, 3}))
            cond.setParam(new int[] {to, 3});
    }

    public static boolean current(GameQuest quest) {
        return quest != null && quest.getState() == QUEST_STATE_UNFINISHED
                && quest.getMainQuest().isActive()
                && quest.getOwner().getQuestManager().getQuestById(quest.getSubQuestId()) == quest;
    }

    public static boolean canTransmit(GameQuest quest) {
        if (current(quest)) return true;
        // The client may send the transmit immediately after completing a talk or plot.
        if (quest.getState() != QUEST_STATE_FINISHED) return false;
        return quest.getMainQuest().getActiveQuests().stream().anyMatch(next ->
                next.getQuestData().getAcceptCond().stream().anyMatch(c ->
                        c.getType() == QuestCond.QUEST_COND_STATE_EQUAL
                                && c.getParam()[0] == quest.getSubQuestId() && c.getParam()[1] == 3));
    }

    static void resume(GameMainQuest main) {
        if (!main.getActiveQuests().isEmpty()) return;
        if (main.getParentQuestId() == 79060 || main.getParentQuestId() == 79065) {
            int id = main.getParentQuestId() == 79060 ? 7906002 : 7906510;
            var step = main.getChildQuestById(id);
            var prev = main.getChildQuestById(id == 7906002 ? 7906001 : 7906518);
            if (step != null && step.getState() == QUEST_STATE_FAILED && prev != null
                    && prev.getState() == QUEST_STATE_FINISHED && main.getChildQuests().values().stream()
                            .noneMatch(other -> other.getQuestData().getOrder() > step.getQuestData().getOrder()
                                    && other.getState() != QUEST_STATE_UNSTARTED)) {
                main.getQuestManager().addQuest(id);
            }
            return;
        }
        if (main.getParentQuestId() != 40162) return;
        for (int id : new int[] {4016210, 4016238}) {
            var step = main.getChildQuestById(id);
            var prev = main.getChildQuestById(id == 4016210 ? 4016219 : 4016234);
            if (prev != null && prev.getState() == QUEST_STATE_FINISHED && step != null
                    && step.getState() == QUEST_STATE_UNSTARTED
                    && main.getChildQuests().values().stream().noneMatch(q ->
                            q.getQuestData().getOrder() > step.getQuestData().getOrder()
                                    && q.getState() != QUEST_STATE_UNSTARTED)) {
                main.getQuestManager().addQuest(step.getQuestData());
                return;
            }
        }
    }

    static void afterFinish(GameQuest quest) {
        if (quest.getSubQuestId() != 4016217) return;
        // The exported DEL_ALL_SPECIFIC_PACK_ITEM has no handler in this build.
        var inventory = quest.getOwner().getInventory();
        for (int id : List.of(121007, 121008, 121009)) {
            int count = inventory.getItemCountById(id);
            if (count > 0) inventory.removeItemById(id, count);
        }
    }

    static void recheck(GameQuest quest) {
        if (!supports(quest.getMainQuestId())) return;
        var main = quest.getMainQuest();
        var conditions = quest.getQuestData().getFinishCond();
        // The giant's retry dialogue rolls back its own branch. Its terminal
        // monitor must also be listening while that branch is still active.
        if (quest.getMainQuestId() == 79064 && quest.getSubQuestId() != 7906407) {
            var end = main.getChildQuestById(7906407);
            if (end != null && end.getState() == QUEST_STATE_UNSTARTED)
                main.getQuestManager().addQuest(end.getQuestData());
        }
        if (quest.getSubQuestId() == 7906015) {
            var first = main.getChildQuestById(7906014);
            if (first != null && first.getState() == QUEST_STATE_UNSTARTED)
                main.getQuestManager().addQuest(first.getQuestData());
        }
        if (quest.getSubQuestId() == 7906010 || quest.getSubQuestId() == 7906029)
            main.tryFinishSubQuests(QUEST_CONTENT_QUEST_VAR_EQUAL, "", 1, main.getQuestVar(1));
        if (conditions.stream().anyMatch(c -> c.getType() == QUEST_CONTENT_QUEST_STATE_EQUAL)) {
            main.tryFinishSubQuests(QUEST_CONTENT_QUEST_STATE_EQUAL, "", quest.getSubQuestId(), 2);
        }
        // Replay only talks which are intentionally reused by a hidden follow-up.
        // Later visible steps may require a fresh conversation with the same NPC.
        if (current(quest) && "QUEST_HIDDEN".equals(quest.getQuestData().getShowType())
                && conditions.stream().allMatch(c -> c.getType() == QUEST_CONTENT_COMPLETE_TALK)) {
            for (var c : conditions) {
                if (main.getTalks().containsKey(c.getParam()[0])) {
                    main.tryFinishSubQuests(QUEST_CONTENT_COMPLETE_TALK, "", c.getParam()[0]);
                    break;
                }
            }
        }
        if (current(quest)) checkScene(quest);
    }

    public static void entered(Player player) {
        var manager = player.getQuestManager();
        for (int parent : new int[] {40164, 79067}) {
            var main = manager.getMainQuestById(parent);
            if (main != null && main.isActive()) {
                for (var quest : main.getActiveQuests()) manager.queueAction(() -> checkScene(quest));
            }
        }
    }

    private static void checkScene(GameQuest quest) {
        if (!current(quest) || quest.getOwner().getSceneLoadState() != Player.SceneLoadState.LOADED) return;
        int id = quest.getOwner().getSceneId();
        if (quest.getQuestData().getFinishCond().stream().anyMatch(c ->
                c.getType() == QUEST_CONTENT_PRESENT_AT_SPECIFIC_SCENE && c.getParam()[0] == id)) {
            quest.getMainQuest().tryFinishSubQuests(QUEST_CONTENT_PRESENT_AT_SPECIFIC_SCENE, "", id);
        }
    }

    /** The missing group normally supplies the horn and lamp and handles the offerings. */
    public static boolean give(GameQuest quest, int giving) {
        if (!current(quest)) return false;
        boolean horn = giving == 7906001 && quest.getSubQuestId() == 7906014;
        if (!horn && !(giving == 7906002 && quest.getSubQuestId() == 7906019)) return false;
        var main = quest.getMainQuest();
        var source = main.getChildQuestById(horn ? 7906011 : 7906008);
        var inventory = quest.getOwner().getInventory();
        int item = horn ? 120889 : 120888;
        if (inventory.getItemCountById(item) == 0) {
            if (source == null || source.getState() != QUEST_STATE_FINISHED
                    || !inventory.addItem(item, 1, emu.grasscutter.game.props.ActionReason.QuestItem)) return false;
        }
        if (!inventory.removeItemById(item, 1)) return false;
        main.getQuestManager().queueAction(() -> {
            if (current(quest)) main.tryFinishSubQuests(QUEST_CONTENT_FINISH_ITEM_GIVING, "", giving, 0);
        });
        return true;
    }

    /** Route only the active step's configured Lua key. Other chapters can reuse the same key. */
    public static void notifyLua(GameQuest quest, String key) {
        var main = quest.getMainQuest();
        main.getQuestManager().queueAction(() -> {
            if (!current(quest) || quest.getQuestData().getFinishCond().stream().noneMatch(c ->
                    c.getType() == QUEST_CONTENT_LUA_NOTIFY && key.equals(c.getParamStr()))) return;
            var progress = quest.getOwner().getPlayerProgress();
            progress.addToCurrentProgress(key, 1);
            main.tryFinishSubQuests(QUEST_CONTENT_LUA_NOTIFY, key, 0);
        });
    }
}
