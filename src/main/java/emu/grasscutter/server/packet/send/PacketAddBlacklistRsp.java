package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.friends.Friendship;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.AddBlacklistRspOuterClass.AddBlacklistRsp;

public class PacketAddBlacklistRsp extends BasePacket {
    public PacketAddBlacklistRsp(Friendship friendship, int retcode) {
        super(PacketOpcodes.AddBlacklistRsp);
        var proto = AddBlacklistRsp.newBuilder().setRetcode(retcode);
        if (friendship != null) proto.setTargetFriendBrief(friendship.toProto());
        this.setData(proto);
    }
}
