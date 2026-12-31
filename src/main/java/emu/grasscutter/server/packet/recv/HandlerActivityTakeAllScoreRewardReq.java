package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.activity.BirdBallScoreRewards48;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ActivityTakeAllScoreRewardReqOuterClass.ActivityTakeAllScoreRewardReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketActivityTakeAllScoreRewardRsp;

@Opcodes(PacketOpcodes.ActivityTakeAllScoreRewardReq)
public final class HandlerActivityTakeAllScoreRewardReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        int activityId = ActivityTakeAllScoreRewardReq.parseFrom(payload).getActivityId();
        var result = BirdBallScoreRewards48.claimAll(session.getPlayer(), activityId);
        session.send(new PacketActivityTakeAllScoreRewardRsp(activityId, result));
    }
}
