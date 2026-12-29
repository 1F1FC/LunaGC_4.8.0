package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.world.World;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ChangeGameTimeReqOuterClass.ChangeGameTimeReq;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketChangeGameTimeRsp;

@Opcodes(PacketOpcodes.ChangeGameTimeReq)
public class HandlerChangeGameTimeReq extends PacketHandler {
    // 4.8 Retcode, absent from the bundled Java enum.
    private static final int RET_PLAYER_TIME_LOCKED = 129;

    static int checkClockAccess(Player player, World world) {
        if (world == null) return Retcode.RET_NOT_IN_PLAYER_WORLD_VALUE;
        if (world.getHost() != player) return Retcode.RET_MP_NOT_IN_MY_WORLD_VALUE;
        return world.isTimeLocked() ? RET_PLAYER_TIME_LOCKED : Retcode.RET_SUCC_VALUE;
    }

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = ChangeGameTimeReq.parseFrom(payload);

        var player = session.getPlayer();
        var world = player.getWorld();
        int result = checkClockAccess(player, world);
        if (result == 0 && !world.tryChangeTime(req.getGameTime(), req.getExtraDays())) {
            result = Retcode.RET_FAIL_VALUE;
        }
        player.sendPacket(
                result == 0
                        ? new PacketChangeGameTimeRsp(player, req.getExtraDays())
                        : new PacketChangeGameTimeRsp(result));
    }
}
