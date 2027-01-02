package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.quest.enums.QuestContent;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AddQuestContentProgressReqOuterClass.AddQuestContentProgressReq;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketAddQuestContentProgressRsp;

@Opcodes(PacketOpcodes.AddQuestContentProgressReq)
public class HandlerAddQuestContentProgressReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = AddQuestContentProgressReq.parseFrom(payload);

        // Only the client plot trigger is supported. Other events (kills, rewards, etc.)
        // must come from the corresponding server systems.
        boolean valid = req.getContentType() == QuestContent.QUEST_CONTENT_FINISH_PLOT.getValue()
                && req.getParam() > 0 && req.getAddProgress() == 1;
        if (valid) {
            if (emu.grasscutter.game.quest.FairyTalesQuest48.supports(req.getParam() / 100))
                emu.grasscutter.Grasscutter.getLogger().info("[FairyQuest] plot request={}", req.getParam());
            session.getPlayer().getQuestManager().queueEvent(
                    QuestContent.QUEST_CONTENT_FINISH_PLOT, req.getParam());
        }
        session.send(new PacketAddQuestContentProgressRsp(
                req.getContentType(), valid ? Retcode.RET_SUCC : Retcode.RET_QUEST_CONTENT_ERROR));
    }
}
