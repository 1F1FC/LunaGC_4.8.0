package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.DeleteFriendRspOuterClass.DeleteFriendRsp;

public class PacketDeleteFriendRsp extends BasePacket {

    public PacketDeleteFriendRsp(int targetUid) {
        this(targetUid, 0);
    }

    public PacketDeleteFriendRsp(int targetUid, int retcode) {
        super(PacketOpcodes.DeleteFriendRsp);

        DeleteFriendRsp proto =
                DeleteFriendRsp.newBuilder().setTargetUid(targetUid).setRetcode(retcode).build();

        this.setData(proto);
    }
}
