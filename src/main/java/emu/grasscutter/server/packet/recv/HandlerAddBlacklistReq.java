package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AddBlacklistReqOuterClass.AddBlacklistReq;
import emu.grasscutter.server.game.GameSession;

@Opcodes(PacketOpcodes.AddBlacklistReq)
public class HandlerAddBlacklistReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = AddBlacklistReq.parseFrom(payload);
        session.getPlayer().getFriendsList().addToBlacklist(req.getTargetUid());
    }
}
