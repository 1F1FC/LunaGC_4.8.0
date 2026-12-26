package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.SetFriendRemarkNameRspOuterClass.SetFriendRemarkNameRsp;

public class PacketSetFriendRemarkNameRsp extends BasePacket {
    public PacketSetFriendRemarkNameRsp(int uid, String remark, int retcode) {
        super(PacketOpcodes.SetFriendRemarkNameRsp);
        this.setData(
                SetFriendRemarkNameRsp.newBuilder()
                        .setUid(uid)
                        .setRemarkName(remark)
                        .setIsClearRemark(remark.isEmpty())
                        .setRetcode(retcode));
    }
}
