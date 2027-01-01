package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GetActivityInfoReqOuterClass;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketGetActivityInfoRsp;
import java.util.HashSet;

@Opcodes(PacketOpcodes.GetActivityInfoReq)
public class HandlerGetActivityInfoReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = GetActivityInfoReqOuterClass.GetActivityInfoReq.parseFrom(payload);
        var ids = new HashSet<>(req.getActivityIdListList());
        var manager = session.getPlayer().getActivityManager();
        if (ids.contains(2032) || ids.contains(5201)) manager.sendActivityNavigation();
        session.send(new PacketGetActivityInfoRsp(ids, manager));
    }
}
