package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.RemoveBlacklistReqOuterClass.RemoveBlacklistReq;
import emu.grasscutter.server.game.GameSession;

@Opcodes(PacketOpcodes.RemoveBlacklistReq)
public class HandlerRemoveBlacklistReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = RemoveBlacklistReq.parseFrom(payload);
        session.getPlayer().getFriendsList().removeFromBlacklist(req.getTargetUid());
    }
}
