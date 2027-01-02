package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.NpcTalkReqOuterClass.NpcTalkReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketNpcTalkRsp;

@Opcodes(PacketOpcodes.NpcTalkReq)
public class HandlerNpcTalkReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = NpcTalkReq.parseFrom(payload);

        int npcEntityId = req.getNpcEntityId() != 0 ? req.getNpcEntityId() : req.getEntityId();
        var player = session.getPlayer();
        if (req.getNpcEntityId() == 0 && npcEntityId != 0 && player.getScene() != null
                && player.getScene().getFairyTalesQuests() != null
                && player.getScene().getEntityById(npcEntityId) == player.getTeamManager().getCurrentAvatarEntity()) {
            var speaker = player.getScene().getFairyTalesQuests().speaker(player, req.getTalkId());
            if (speaker != null) npcEntityId = speaker.getId();
        }
        if (emu.grasscutter.game.quest.FairyTalesQuest48.supports(req.getTalkId() / 100))
            emu.grasscutter.Grasscutter.getLogger().info("[FairyQuest] talk request={} speaker={}",
                    req.getTalkId(), npcEntityId);
        player.getTalkManager().triggerTalkAction(req.getTalkId(), npcEntityId);
        session.send(new PacketNpcTalkRsp(req.getNpcEntityId(), req.getTalkId(), req.getEntityId()));
    }
}
