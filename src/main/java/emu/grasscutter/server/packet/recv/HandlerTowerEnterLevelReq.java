package emu.grasscutter.server.packet.recv;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.TowerEnterLevelReqOuterClass.TowerEnterLevelReq;
import emu.grasscutter.server.game.GameSession;

@Opcodes(PacketOpcodes.TowerEnterLevelReq)
public class HandlerTowerEnterLevelReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        TowerEnterLevelReq req = TowerEnterLevelReq.parseFrom(payload);

        Grasscutter.getLogger()
                .info(
                        "[Tower48] enter uid={} floor={} level={} point={}",
                        session.getPlayer().getUid(),
                        session.getPlayer().getTowerManager().getCurrentFloorId(),
                        session.getPlayer().getTowerManager().getCurrentLevel(),
                        req.getEnterPointId());
        session.getPlayer().getTowerManager().enterLevel(req.getEnterPointId());
    }
}
