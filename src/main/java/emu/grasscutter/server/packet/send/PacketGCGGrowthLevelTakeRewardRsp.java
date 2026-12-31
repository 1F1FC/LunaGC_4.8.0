package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GCGGrowthLevelTakeRewardRspOuterClass.GCGGrowthLevelTakeRewardRsp;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;

public final class PacketGCGGrowthLevelTakeRewardRsp extends BasePacket {
    public PacketGCGGrowthLevelTakeRewardRsp(int level) {
        super(PacketOpcodes.GCGGrowthLevelTakeRewardRsp);
        setData(GCGGrowthLevelTakeRewardRsp.newBuilder().setLevel(level).setRetcode(Retcode.RET_FAIL_VALUE));
    }
}
