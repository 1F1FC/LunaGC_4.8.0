package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.packet.send.*;

@Opcodes(PacketOpcodes.HomeResourceTakeFetterExpReq)
public class HandlerHomeResourceTakeFetterExpReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {

        var player = session.getPlayer();
        var home = player.getHome();
        var result = home == null ? Retcode.RET_FAIL : home.takeHomeFetter(player);
        session.send(new PacketHomeResourceTakeFetterExpRsp(player, result));
        if (result == Retcode.RET_SUCC) session.send(new PacketHomeResourceNotify(player));
    }
}
