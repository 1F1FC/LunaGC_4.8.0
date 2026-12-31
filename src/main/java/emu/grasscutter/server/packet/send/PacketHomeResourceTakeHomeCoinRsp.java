package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto.HomeResourceTakeHomeCoinRspOuterClass;

public class PacketHomeResourceTakeHomeCoinRsp extends BasePacket {
    public PacketHomeResourceTakeHomeCoinRsp(Player player, Retcode result) {
        super(PacketOpcodes.HomeResourceTakeHomeCoinRsp);
        setData(HomeResourceTakeHomeCoinRspOuterClass.HomeResourceTakeHomeCoinRsp.newBuilder()
                .setRetcode(result.getNumber())
                .setHomeCoin(PacketHomeResourceNotify.snapshot(player, true)));
    }
}
