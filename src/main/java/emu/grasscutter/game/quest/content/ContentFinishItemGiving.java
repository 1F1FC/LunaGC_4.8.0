package emu.grasscutter.game.quest.content;

import emu.grasscutter.data.excels.quest.QuestData;
import emu.grasscutter.game.quest.*;
import emu.grasscutter.game.quest.enums.QuestContent;

@QuestValueContent(QuestContent.QUEST_CONTENT_FINISH_ITEM_GIVING)
public final class ContentFinishItemGiving extends BaseContent {
    @Override
    public boolean execute(
            GameQuest quest, QuestData.QuestContentCondition condition, String paramStr, int... params) {
        // The second offering is submitted in a separate interaction. Preserve
        // the first one using its persisted objective, including across relogs.
        if (quest.getSubQuestId() == 7906015 && condition.getParam()[0] == 7906001) {
            var first = quest.getMainQuest().getChildQuestById(7906014);
            if (first != null && first.getState() == emu.grasscutter.game.quest.enums.QuestState.QUEST_STATE_FINISHED)
                return true;
        }
        return condition.getParam()[0] == params[0]
                && (condition.getParam()[1] == 0 || condition.getParam()[1] == params[1]);
    }
}
