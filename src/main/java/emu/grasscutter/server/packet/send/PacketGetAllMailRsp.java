package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GetAllMailRspOuterClass.GetAllMailRsp;

public final class PacketGetAllMailRsp extends BasePacket {
    public PacketGetAllMailRsp(boolean collected) {
        super(PacketOpcodes.GetAllMailRsp);
        setData(GetAllMailRsp.newBuilder().setIsCollected(collected).build());
    }
}
