package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.server.game.GameSession;

@Opcodes(PacketOpcodes.GetPlayerBlacklistReq)
public class HandlerGetPlayerBlacklistReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        session.getPlayer().getFriendsList().loadFromDatabase();
        session.send(
                new emu.grasscutter.server.packet.send.PacketGetPlayerBlacklistRsp(session.getPlayer()));
    }
}
