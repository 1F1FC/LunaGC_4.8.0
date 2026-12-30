package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.world.RoleCombatRoom48;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.server.game.GameSession;

/** The map's preparation-room button sends a dedicated empty request, rather than a waypoint. */
@Opcodes(6994)
public final class HandlerRoleCombatEnterRestRoomReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) {
        RoleCombatRoom48.enterRestRoom(session.getPlayer());
    }
}
