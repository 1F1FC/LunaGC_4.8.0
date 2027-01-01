package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.RechargeDiskMessages48;
import emu.grasscutter.server.game.GameSession;

@Opcodes(RechargeDiskMessages48.PREVIEW)
public final class HandlerRechargeDiskGetTrialAvatarReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) {
        RechargeDiskMessages48.preview(session.getPlayer(), payload);
    }
}
