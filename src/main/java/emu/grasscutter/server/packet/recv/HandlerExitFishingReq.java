package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ExitFishingReqOuterClass.ExitFishingReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketExitFishingRsp;

@Opcodes(PacketOpcodes.ExitFishingReq)
public final class HandlerExitFishingReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        ExitFishingReq.parseFrom(payload);
        session.send(new PacketExitFishingRsp());
        session.getPlayer().getTeamManager().getFishing().exit();
    }
}
