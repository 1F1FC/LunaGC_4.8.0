package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.activity.BirdBallScoreRewards48;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ActivityTakeAllScoreRewardRspOuterClass.ActivityTakeAllScoreRewardRsp;

public final class PacketActivityTakeAllScoreRewardRsp extends BasePacket {
    public PacketActivityTakeAllScoreRewardRsp(int activityId, BirdBallScoreRewards48.Result result) {
        super(PacketOpcodes.ActivityTakeAllScoreRewardRsp);
        setData(ActivityTakeAllScoreRewardRsp.newBuilder()
                .setActivityId(activityId)
                .setRetcode(result.retcode().getNumber())
                .addAllRewardConfigList(result.ids()));
    }
}
