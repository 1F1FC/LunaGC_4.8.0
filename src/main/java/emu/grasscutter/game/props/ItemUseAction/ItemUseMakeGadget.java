package emu.grasscutter.game.props.ItemUseAction;

import emu.grasscutter.game.entity.EntityVehicle;
import emu.grasscutter.game.entity.EntityXiaoLantern;
import emu.grasscutter.game.props.ItemUseOp;

public class ItemUseMakeGadget extends ItemUseInt {
    public ItemUseMakeGadget(String[] useParam) {
        super(useParam);
    }

    @Override
    public ItemUseOp getItemUseOp() {
        return ItemUseOp.ITEM_USE_MAKE_GADGET;
    }

    @Override
    public boolean useItem(UseItemParams params) {
        var player = params.player;
        if (params.usedItemId == EntityXiaoLantern.ITEM_ID) {
            if (this.i != EntityXiaoLantern.GADGET_ID || params.count != 1) return false;
            var lantern = EntityXiaoLantern.spawn(player, null);
            if (lantern == null) return false;
            lantern.notifyRelease(0);
            return true; // InventorySystem consumes the item on the ordinary UseItemReq path.
        }
        var scene = player.getScene();
        var pos = player.getPosition().nearby2d(1f);
        var rot = player.getRotation().clone();
        var e = new EntityVehicle(scene, player, this.i, 0, pos, rot);
        scene.addEntity(e);
        return true;
    }
}
