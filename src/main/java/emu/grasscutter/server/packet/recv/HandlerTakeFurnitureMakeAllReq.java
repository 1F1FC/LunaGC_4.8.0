package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.server.game.GameSession;

@Opcodes(1)
public final class HandlerTakeFurnitureMakeAllReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) {
        session.getPlayer().getFurnitureManager().takeAll();
    }
}
