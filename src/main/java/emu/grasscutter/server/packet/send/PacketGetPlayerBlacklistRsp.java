package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GetPlayerBlacklistRspOuterClass.GetPlayerBlacklistRsp;

public class PacketGetPlayerBlacklistRsp extends BasePacket {
    public PacketGetPlayerBlacklistRsp(Player player) {
        super(PacketOpcodes.GetPlayerBlacklistRsp);
        var proto = GetPlayerBlacklistRsp.newBuilder();
        for (var friendship : player.getFriendsList().getBlacklistSnapshot()) {
            proto.addBlacklist(friendship.toProto());
        }
        this.setData(proto);
    }
}
