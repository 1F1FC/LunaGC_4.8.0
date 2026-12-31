package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.Opcodes;
import emu.grasscutter.net.packet.PacketHandler;
import emu.grasscutter.net.proto48.ActivityEntryMessages48;
import emu.grasscutter.server.game.GameSession;

@Opcodes(20780)
public final class HandlerRoleCombatAgainReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) {
        ActivityEntryMessages48.replayStage(session.getPlayer(), payload, true);
    }
}
