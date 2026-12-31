package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GCGGrowthLevelTakeRewardReqOuterClass.GCGGrowthLevelTakeRewardReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketGCGGrowthLevelTakeRewardRsp;

/** GCG progression is not implemented. This request used to consume a home trust reward. */
@Opcodes(PacketOpcodes.GCGGrowthLevelTakeRewardReq)
public final class HandlerGCGGrowthLevelTakeRewardReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        int level = GCGGrowthLevelTakeRewardReq.parseFrom(payload).getLevel();
        session.send(new PacketGCGGrowthLevelTakeRewardRsp(level));
    }
}
