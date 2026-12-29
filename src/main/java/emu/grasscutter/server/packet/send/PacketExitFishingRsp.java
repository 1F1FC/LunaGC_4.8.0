package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ExitFishingRspOuterClass.ExitFishingRsp;

public final class PacketExitFishingRsp extends BasePacket {
    public PacketExitFishingRsp() {
        super(PacketOpcodes.ExitFishingRsp);
        setData(ExitFishingRsp.getDefaultInstance());
    }
}
