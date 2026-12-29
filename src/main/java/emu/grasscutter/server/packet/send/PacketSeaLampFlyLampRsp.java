package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto.SeaLampFlyLampRspOuterClass.SeaLampFlyLampRsp;

public class PacketSeaLampFlyLampRsp extends BasePacket {
    public PacketSeaLampFlyLampRsp(int itemId, Retcode result) {
        super(PacketOpcodes.SeaLampFlyLampRsp);
        setData(
                SeaLampFlyLampRsp.newBuilder()
                        .setRetcode(result.getNumber())
                        .setItemId(itemId)
                        .setItemNum(result == Retcode.RET_SUCC ? 1 : 0));
    }
}
