package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.world.Position;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.FishCastRodReqOuterClass.FishCastRodReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketFishCastRodRsp;

@Opcodes(PacketOpcodes.FishCastRodReq)
public final class HandlerFishCastRodReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var request = FishCastRodReq.parseFrom(payload);
        var fishing = session.getPlayer().getTeamManager().getFishing();
        var target = request.hasPos() ? new Position(request.getPos()) : null;
        session.send(new PacketFishCastRodRsp(fishing.cast(target)));
    }
}
