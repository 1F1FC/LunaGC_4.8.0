package emu.grasscutter.game.quest.exec;

import emu.grasscutter.data.excels.quest.QuestData;
import emu.grasscutter.game.quest.*;
import emu.grasscutter.game.quest.enums.QuestExec;
import emu.grasscutter.game.quest.handlers.QuestExecHandler;

@QuestValueExec(QuestExec.QUEST_EXEC_MODIFY_ARANARA_COLLECTION_STATE)
public final class ExecModifyAranaraCollectionState extends QuestExecHandler {
    @Override
    public boolean execute(GameQuest quest, QuestData.QuestExecParam action, String... params) {
        if (params == null || params.length < 3 || !"1".equals(params[0])) return false;
        Aranyaka48.sendAlbum(quest.getOwner());
        return true;
    }
}
