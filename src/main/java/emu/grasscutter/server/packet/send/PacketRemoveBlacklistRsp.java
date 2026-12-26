package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.RemoveBlacklistRspOuterClass.RemoveBlacklistRsp;

public class PacketRemoveBlacklistRsp extends BasePacket {
    public PacketRemoveBlacklistRsp(int uid, int retcode) {
        super(PacketOpcodes.RemoveBlacklistRsp);
        this.setData(RemoveBlacklistRsp.newBuilder().setTargetUid(uid).setRetcode(retcode));
    }
}
