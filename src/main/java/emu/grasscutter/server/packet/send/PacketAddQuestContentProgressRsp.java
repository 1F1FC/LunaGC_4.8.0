package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AddQuestContentProgressRspOuterClass;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;

public class PacketAddQuestContentProgressRsp extends BasePacket {

    public PacketAddQuestContentProgressRsp(int contentType) {
        this(contentType, Retcode.RET_SUCC);
    }

    public PacketAddQuestContentProgressRsp(int contentType, Retcode result) {
        super(PacketOpcodes.AddQuestContentProgressRsp);

        var proto = AddQuestContentProgressRspOuterClass.AddQuestContentProgressRsp.newBuilder();

        proto.setContentType(contentType).setRetcode(result.getNumber());

        this.setData(proto);
    }
}
