package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto.SkipPlayerGameTimeReqOuterClass.SkipPlayerGameTimeReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketSkipPlayerGameTimeRsp;

@Opcodes(PacketOpcodes.SkipPlayerGameTimeReq)
public class HandlerSkipPlayerGameTimeReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = SkipPlayerGameTimeReq.parseFrom(payload);
        var player = session.getPlayer();

        var world = player.getWorld();
        int result = HandlerChangeGameTimeReq.checkClockAccess(player, world);
        if (result == 0 && !world.trySkipToGameTime(Integer.toUnsignedLong(req.getGameTime()))) {
            result = Retcode.RET_FAIL_VALUE;
        }
        player.sendPacket(
                result == 0
                        ? new PacketSkipPlayerGameTimeRsp(req)
                        : new PacketSkipPlayerGameTimeRsp(result));
    }
}
