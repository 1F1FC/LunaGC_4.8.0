package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto.HomeResourceTakeFetterExpRspOuterClass;

public class PacketHomeResourceTakeFetterExpRsp extends BasePacket {
    public PacketHomeResourceTakeFetterExpRsp(Player player, Retcode result) {
        super(PacketOpcodes.HomeResourceTakeFetterExpRsp);
        setData(HomeResourceTakeFetterExpRspOuterClass.HomeResourceTakeFetterExpRsp.newBuilder()
                .setRetcode(result.getNumber())
                .setFetterExp(PacketHomeResourceNotify.snapshot(player, false)));
    }
}
