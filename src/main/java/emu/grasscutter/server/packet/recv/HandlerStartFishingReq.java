package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.entity.gadget.GadgetFishPool;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.StartFishingReqOuterClass.StartFishingReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketStartFishingRsp;

@Opcodes(PacketOpcodes.StartFishingReq)
public final class HandlerStartFishingReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var request = StartFishingReq.parseFrom(payload);
        int id = request.getFishPoolId();
        var pool = GadgetFishPool.find(session.getPlayer(), id);
        session.send(new PacketStartFishingRsp(id, pool != null && request.getRodEntityId() != 0));
    }
}
