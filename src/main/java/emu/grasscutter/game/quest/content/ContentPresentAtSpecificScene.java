package emu.grasscutter.game.quest.content;

import emu.grasscutter.data.excels.quest.QuestData;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.quest.*;
import emu.grasscutter.game.quest.enums.QuestContent;

@QuestValueContent(QuestContent.QUEST_CONTENT_PRESENT_AT_SPECIFIC_SCENE)
public final class ContentPresentAtSpecificScene extends BaseContent {
    @Override
    public boolean execute(GameQuest quest, QuestData.QuestContentCondition condition,
            String paramStr, int... params) {
        var owner = quest.getOwner();
        return params.length > 0 && owner.getSceneLoadState() == Player.SceneLoadState.LOADED
                && owner.getSceneId() == params[0] && condition.getParam()[0] == params[0];
    }
}
