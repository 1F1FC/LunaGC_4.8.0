package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.props.EnterReason;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AnchorPointOpReqOuterClass.AnchorPointOpReq;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.event.player.PlayerTeleportEvent.TeleportType;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketAnchorPointDataNotify;
import emu.grasscutter.server.packet.send.PacketAnchorPointOpRsp;

@Opcodes(PacketOpcodes.AnchorPointOpReq)
public class HandlerAnchorPointOpReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = AnchorPointOpReq.parseFrom(payload);
        var player = session.getPlayer();
        var result = Retcode.RET_FAIL;
        synchronized (player) {
            var anchor = player.getPortableAnchor();
            if (anchor != null && anchor.isActive() && anchor.getId() == req.getAnchorPointId()) {
                if (req.getAnchorPointOpType() == 1) {
                    anchor.removeEntity();
                    player.setPortableAnchor(null);
                    player.save();
                    session.send(new PacketAnchorPointDataNotify(player));
                    result = Retcode.RET_SUCC;
                } else if (req.getAnchorPointOpType() == 2
                        && player.getWorld() != null
                        && player.getCurHomeWorld() == null
                        && !player.getWorld().isMultiplayer()
                        && player
                                .getWorld()
                                .transferPlayerToScene(
                                        player,
                                        anchor.getSceneId(),
                                        TeleportType.WAYPOINT,
                                        EnterReason.AnchorPoint,
                                        null,
                                        anchor.getPosition().clone())) {
                    result = Retcode.RET_SUCC;
                }
            } else session.send(new PacketAnchorPointDataNotify(player));
        }
        session.send(
                new PacketAnchorPointOpRsp(req.getAnchorPointId(), req.getAnchorPointOpType(), result));
    }
}
