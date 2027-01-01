package emu.grasscutter.server.packet.recv;

import static emu.grasscutter.net.proto48.ClientPlayMessages48.integer;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.game.activity.FairyTalesToyDraw48;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.server.game.GameSession;

@Opcodes(1)
public final class HandlerFairyTalesToyDrawReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) {
        int area = 0, count = 0;
        try {
            var request = UnknownFieldSet.parseFrom(payload);
            if (request.getField(14).getVarintList().size() == 1) area = integer(request, 14);
            if (request.getField(1).getVarintList().size() == 1) count = integer(request, 1);
        } catch (InvalidProtocolBufferException invalid) {
            // Reply with an error so the client can release its pending request.
        }
        session.send(FairyTalesToyDraw48.draw(session.getPlayer(), area, count));
    }
}
