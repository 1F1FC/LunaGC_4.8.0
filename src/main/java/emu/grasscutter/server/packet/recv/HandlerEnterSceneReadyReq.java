package emu.grasscutter.server.packet.recv;

import emu.grasscutter.game.world.RoleCombatRoom48;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.*;

@Opcodes(PacketOpcodes.EnterSceneReadyReq)
public class HandlerEnterSceneReadyReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) {
        session.send(new PacketEnterScenePeerNotify(session.getPlayer()));
        // Supply the no-group NPC conditions before the client initializes the room.
        var story = RoleCombatRoom48.missingStory(session.getPlayer());
        if (!story.isEmpty()) session.send(new PacketQuestListUpdateNotify(story));
        session.send(new PacketEnterSceneReadyRsp(session.getPlayer()));
    }
}
