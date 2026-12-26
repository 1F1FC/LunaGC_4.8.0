package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.TowerAllDataReqOuterClass.TowerAllDataReq;
import emu.grasscutter.server.game.GameSession;

@Opcodes(PacketOpcodes.TowerAllDataReq)
public class HandlerTowerAllDataReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var request = TowerAllDataReq.parseFrom(payload);
        session.getPlayer().getTowerManager().sendAllData(request.getIsInteract());
    }
}
