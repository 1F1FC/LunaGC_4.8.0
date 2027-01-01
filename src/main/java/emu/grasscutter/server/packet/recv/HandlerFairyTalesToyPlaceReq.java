package emu.grasscutter.server.packet.recv;

import static emu.grasscutter.net.proto48.ClientPlayMessages48.integer;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.CustomGadgetTreeInfoOuterClass.CustomGadgetTreeInfo;
import emu.grasscutter.net.proto48.FairyTalesToyMessages48;
import emu.grasscutter.server.game.GameSession;

@Opcodes(1)
public final class HandlerFairyTalesToyPlaceReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) {
        var player = session.getPlayer();
        var scene = player.getScene();
        var boxes = scene == null ? null : scene.getFairyTalesGiftBoxes();
        int entityId = 0;
        boolean success = false;
        try {
            var req = UnknownFieldSet.parseFrom(payload);
            if (req.getField(13).getVarintList().size() == 1) entityId = integer(req, 13);
            var trees = req.getField(12).getLengthDelimitedList();
            // A present, empty tree clears the shelf. A missing tree is not a clear operation.
            if (boxes != null && entityId > 0 && trees.size() == 1 && trees.get(0).size() <= 4096)
                success = boxes.place(player, entityId, CustomGadgetTreeInfo.parseFrom(trees.get(0)));
        } catch (InvalidProtocolBufferException invalid) {
            // Reply even on bad input so the editor can leave its waiting state.
        }
        session.send(FairyTalesToyMessages48.placementReply(entityId, success ? 0 : -1));
    }
}
