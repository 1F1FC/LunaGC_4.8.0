package emu.grasscutter.game.entity.gadget;

import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.InteractTypeOuterClass.InteractType;
import emu.grasscutter.net.proto.ResinCostTypeOuterClass.ResinCostType;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto.SceneGadgetInfoOuterClass.SceneGadgetInfo;
import emu.grasscutter.server.packet.send.PacketGadgetInteractRsp;

public final class GadgetRewardStatue extends GadgetContent {

    public GadgetRewardStatue(EntityGadget gadget) {
        super(gadget);
    }

    public boolean onInteract(Player player, GadgetInteractReq req) {
        var dungeonManager = player.getScene().getDungeonManager();

        boolean useCondensed =
                req.getResinCostType() == ResinCostType.RESIN_COST_TYPE_CONDENSE
                        || (req.getResinCostType() == ResinCostType.RESIN_COST_TYPE_NONE
                                && req.getIsUseCondenseResin());
        var result =
                dungeonManager == null || player.getScene().getChallenge() == null
                        ? Retcode.RET_GADGET_STATUE_NOT_ACTIVE
                        : dungeonManager.claimStatueDrops(player, useCondensed, getGadget().getGroupId());
        player.sendPacket(
                new PacketGadgetInteractRsp(
                        getGadget(), InteractType.INTERACT_TYPE_OPEN_STATUE, null, result));

        return false;
    }

    public void onBuildProto(SceneGadgetInfo.Builder gadgetInfo) {}
}
