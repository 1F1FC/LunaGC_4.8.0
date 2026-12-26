package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.SetFriendRemarkNameReqOuterClass.SetFriendRemarkNameReq;
import emu.grasscutter.server.game.GameSession;

@Opcodes(PacketOpcodes.SetFriendRemarkNameReq)
public class HandlerSetFriendRemarkNameReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = SetFriendRemarkNameReq.parseFrom(payload);
        session.getPlayer().getFriendsList().setFriendRemarkName(req.getUid(), req.getRemarkName());
    }
}
