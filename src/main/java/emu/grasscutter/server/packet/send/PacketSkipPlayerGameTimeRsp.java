package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.*;

public class PacketSkipPlayerGameTimeRsp extends BasePacket {
    public PacketSkipPlayerGameTimeRsp(int retcode) {
        super(PacketOpcodes.SkipPlayerGameTimeRsp);
        this.setData(
                SkipPlayerGameTimeRspOuterClass.SkipPlayerGameTimeRsp.newBuilder().setRetcode(retcode));
    }

    public PacketSkipPlayerGameTimeRsp(SkipPlayerGameTimeReqOuterClass.SkipPlayerGameTimeReq req) {
        super(PacketOpcodes.SkipPlayerGameTimeRsp);

        var proto =
                SkipPlayerGameTimeRspOuterClass.SkipPlayerGameTimeRsp.newBuilder()
                        .setClientGameTime(req.getClientGameTime())
                        .setGameTime(req.getGameTime())
                        .build();

        this.setData(proto);
    }
}
