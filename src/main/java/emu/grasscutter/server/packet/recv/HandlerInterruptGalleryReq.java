package emu.grasscutter.server.packet.recv;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.net.packet.Opcodes;
import emu.grasscutter.net.packet.PacketHandler;
import emu.grasscutter.server.game.GameSession;

@Opcodes(28126)
public final class HandlerInterruptGalleryReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        var player = session.getPlayer();
        var scene = player == null ? null : player.getScene();
        if (scene == null || scene.getPhotograph() == null) return;

        // Native 4.8 GPMIBGCBGMP.gallery_id is a uint32 in field 7.
        var ids = UnknownFieldSet.parseFrom(payload).getField(7).getVarintList();
        if (ids.size() != 1) return;
        long id = ids.get(0);
        if (id <= 0 || id > Integer.MAX_VALUE) return;
        scene.getPhotograph().interrupt(player, (int) id);
    }
}
