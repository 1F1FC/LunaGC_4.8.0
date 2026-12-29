package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.FishCastRodRspOuterClass.FishCastRodRsp;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;

public final class PacketFishCastRodRsp extends BasePacket {
    public PacketFishCastRodRsp(Retcode result) {
        super(PacketOpcodes.FishCastRodRsp);
        setData(FishCastRodRsp.newBuilder().setRetcode(result.getNumber()));
    }
}
