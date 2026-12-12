package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.props.PlayerProperty;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.PropValueOuterClass.PropValue;
import emu.grasscutter.net.proto.SetPlayerPropReqOuterClass.SetPlayerPropReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketSetPlayerPropRsp;

@Opcodes(PacketOpcodes.SetPlayerPropReq)
public class HandlerSetPlayerPropReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var req = SetPlayerPropReq.parseFrom(payload);
        var player = session.getPlayer();

        for (var p : req.getPropListList()) {
            var prop = PlayerProperty.getPropById(p.getType());
            long value = p.getValueCase() == PropValue.ValueCase.IVAL ? p.getIval() : p.getVal();
            if (prop == null
                    || p.getValueCase() == PropValue.ValueCase.FVAL
                    || value < Integer.MIN_VALUE
                    || value > Integer.MAX_VALUE
                    || !player.setProperty(
                            prop, (int) value, prop != PlayerProperty.PROP_IS_MP_MODE_AVAILABLE)) {
                session.send(new PacketSetPlayerPropRsp(1));
                return;
            }
        }

        player.save();
        session.send(new PacketSetPlayerPropRsp(0));
    }
}
