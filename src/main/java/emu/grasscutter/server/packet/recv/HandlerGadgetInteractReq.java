package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.quest.enums.QuestContent;
import emu.grasscutter.game.world.FairyTalesCurrent48;
import emu.grasscutter.game.world.FairyTalesGiftBoxes48;
import emu.grasscutter.game.world.PhotographScene48;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.server.game.GameSession;

@Opcodes(PacketOpcodes.GadgetInteractReq)
public class HandlerGadgetInteractReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        GadgetInteractReq req = GadgetInteractReq.parseFrom(payload);

        var scene = session.getPlayer().getScene();
        var target = scene == null ? null : scene.getEntityById(req.getGadgetEntityId());
        if (target == null) {
            if (scene != null && scene.getFairyTalesCurrent() != null
                    && scene.getFairyTalesCurrent().acknowledge(session.getPlayer(), req)) return;
            session.send(new emu.grasscutter.server.packet.send.PacketGadgetInteractRsp());
            return;
        }
        if (target instanceof FairyTalesCurrent48.Entrance || target instanceof FairyTalesGiftBoxes48.Fixture
                || target instanceof emu.grasscutter.game.world.FairyTalesQuestScene48.Interaction
                || target instanceof PhotographScene48.Worktop) {
            target.onInteract(session.getPlayer(), req);
            return;
        }
        if (target instanceof emu.grasscutter.game.entity.EntityWidget widget
                && widget.openWidgetUi(session.getPlayer(), req)) return;
        if (target instanceof emu.grasscutter.game.entity.EntityGadget gadget
                && emu.grasscutter.game.entity.gadget.Electrograna48.interact(
                        session.getPlayer(), gadget, req)) return;

        session
                .getPlayer()
                .getQuestManager()
                .queueEvent(QuestContent.QUEST_CONTENT_INTERACT_GADGET, req.getGadgetId());
        session.getPlayer().interactWith(req.getGadgetEntityId(), req);
    }
}
