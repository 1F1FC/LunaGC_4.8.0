package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.Opcodes;
import emu.grasscutter.net.packet.PacketHandler;
import emu.grasscutter.net.proto48.ActivityEntryMessages48;
import emu.grasscutter.server.game.GameSession;

@Opcodes(66)
public final class HandlerRoleCombatGetFriendRentAvatarReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        ActivityEntryMessages48.sendBorrowedAvatars(session.getPlayer(), payload);
    }
}
