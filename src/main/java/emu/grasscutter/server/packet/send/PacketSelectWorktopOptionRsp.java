package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.SelectWorktopOptionRspOuterClass.SelectWorktopOptionRsp;

public class PacketSelectWorktopOptionRsp extends BasePacket {

    public PacketSelectWorktopOptionRsp(int entityId, int optionId) {
        this(entityId, optionId, true);
    }

    public PacketSelectWorktopOptionRsp(int entityId, int optionId, boolean accepted) {
        super(PacketOpcodes.SelectWorktopOptionRsp);

        SelectWorktopOptionRsp proto =
                SelectWorktopOptionRsp.newBuilder()
                        .setGadgetEntityId(entityId)
                        .setOptionId(optionId)
                        .setRetcode(accepted ? 0 : emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_SVR_ERROR_VALUE)
                        .build();

        this.setData(proto);
    }
}
