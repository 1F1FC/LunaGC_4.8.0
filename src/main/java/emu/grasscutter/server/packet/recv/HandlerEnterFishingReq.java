package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.entity.gadget.GadgetFishPool;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.EnterFishingReqOuterClass.EnterFishingReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketEnterFishingRsp;

@Opcodes(PacketOpcodes.EnterFishingReq)
public final class HandlerEnterFishingReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var request = EnterFishingReq.parseFrom(payload);
        int id = request.getFishPoolId();
        var pool = GadgetFishPool.find(session.getPlayer(), id);
        var fishing = session.getPlayer().getTeamManager().getFishing();
        session.send(new PacketEnterFishingRsp(id, fishing.enter(pool)));
    }
}
