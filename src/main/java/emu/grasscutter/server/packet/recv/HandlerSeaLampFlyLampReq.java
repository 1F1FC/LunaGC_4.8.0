package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.world.Position;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.SeaLampFlyLampReqOuterClass.SeaLampFlyLampReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketSeaLampFlyLampRsp;

@Opcodes(PacketOpcodes.SeaLampFlyLampReq)
public class HandlerSeaLampFlyLampReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = SeaLampFlyLampReq.parseFrom(payload);
        var result =
                session
                        .getServer()
                        .getInventorySystem()
                        .releaseXiaoLantern(
                                session.getPlayer(),
                                req.getItemId(),
                                req.getItemNum(),
                                req.hasPos() ? new Position(req.getPos()) : null,
                                req.getParam());
        session.send(new PacketSeaLampFlyLampRsp(req.getItemId(), result));
    }
}
