package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.Opcodes;
import emu.grasscutter.net.packet.PacketHandler;
import emu.grasscutter.net.proto48.RedPointMessages48;
import emu.grasscutter.server.game.GameSession;

@Opcodes(RedPointMessages48.UPDATE)
public final class HandlerUpdateRedPointRecordNotify extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        RedPointMessages48.parseUpdate(payload).ifPresent(update -> update.saveChanges(session.getPlayer().getUid()));
    }
}
