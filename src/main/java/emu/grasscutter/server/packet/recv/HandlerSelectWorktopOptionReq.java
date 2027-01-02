package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.quest.enums.QuestContent;
import emu.grasscutter.game.world.PhotographScene48;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.SelectWorktopOptionReqOuterClass.SelectWorktopOptionReq;
import emu.grasscutter.scripts.constants.EventType;
import emu.grasscutter.scripts.data.ScriptArgs;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketSelectWorktopOptionRsp;

@Opcodes(PacketOpcodes.SelectWorktopOptionReq)
public class HandlerSelectWorktopOptionReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        SelectWorktopOptionReq req = SelectWorktopOptionReq.parseFrom(payload);

        boolean accepted = true;
        try {
            var player = session.getPlayer();
            var scene = player.getScene();
            if (scene == null) return;
            GameEntity entity = scene.getEntityById(req.getGadgetEntityId());

            if (!(entity instanceof EntityGadget)) {
                return;
            }
            if (entity instanceof emu.grasscutter.game.world.FairyTalesQuestScene48.Operator quest) {
                accepted = quest.select(player, req.getOptionId());
                return;
            }
            if (entity instanceof PhotographScene48.Worktop photo) {
                accepted = photo.select(player, req.getOptionId());
                return;
            }
            scene.selectWorktopOptionWith(req);
            scene.getScriptManager()
                    .callEvent(
                            new ScriptArgs(
                                    entity.getGroupId(),
                                    EventType.EVENT_SELECT_OPTION,
                                    entity.getConfigId(),
                                    req.getOptionId()));
            player.getQuestManager()
                    .queueEvent(
                            QuestContent.QUEST_CONTENT_WORKTOP_SELECT, entity.getConfigId(), req.getOptionId());
        } finally {
            // Always send packet
            session.send(new PacketSelectWorktopOptionRsp(req.getGadgetEntityId(), req.getOptionId(), accepted));
        }
    }
}
