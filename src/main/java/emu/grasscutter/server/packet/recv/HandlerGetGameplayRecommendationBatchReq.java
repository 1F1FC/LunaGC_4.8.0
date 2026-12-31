package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.Opcodes;
import emu.grasscutter.net.packet.PacketHandler;
import emu.grasscutter.net.proto48.GameplayRecommendation48;
import emu.grasscutter.server.game.GameSession;

@Opcodes(GameplayRecommendation48.REQUEST)
public final class HandlerGetGameplayRecommendationBatchReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        GameplayRecommendation48.handle(session.getPlayer(), payload);
    }
}
