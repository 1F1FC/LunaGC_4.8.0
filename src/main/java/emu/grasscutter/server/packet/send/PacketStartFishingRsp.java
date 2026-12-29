package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto.StartFishingRspOuterClass.StartFishingRsp;

public final class PacketStartFishingRsp extends BasePacket {
    public PacketStartFishingRsp(int id, boolean allowed) {
        super(PacketOpcodes.StartFishingRsp);
        setData(
                StartFishingRsp.newBuilder()
                        .setFishPoolId(id)
                        .setRetcode(allowed ? 0 : Retcode.RET_FISH_STATE_ERROR_VALUE));
    }
}
