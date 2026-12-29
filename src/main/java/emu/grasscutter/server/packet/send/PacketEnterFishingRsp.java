package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.EnterFishingRspOuterClass.EnterFishingRsp;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;

public final class PacketEnterFishingRsp extends BasePacket {
    public PacketEnterFishingRsp(int id, boolean allowed) {
        super(PacketOpcodes.EnterFishingRsp);
        setData(
                EnterFishingRsp.newBuilder()
                        .setFishPoolId(id)
                        .setRetcode(allowed ? 0 : Retcode.RET_FISH_STATE_ERROR_VALUE));
    }
}
