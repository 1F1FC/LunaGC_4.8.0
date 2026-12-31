package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.ItemAddHintNotifyOuterClass.ItemAddHintNotify;
import emu.grasscutter.net.proto.ItemHintOuterClass.ItemHint;
import java.util.Collection;

public class PacketItemAddHintNotify extends BasePacket {

    public PacketItemAddHintNotify(GameItem item, ActionReason reason) {
        super(PacketOpcodes.ItemAddHintNotify);

        ItemAddHintNotify proto =
                ItemAddHintNotify.newBuilder()
                        .addItemList(item.toItemHintProto())
                        .setReason(reason.getValue())
                        .build();

        this.setData(proto);
    }

    public PacketItemAddHintNotify(ActionReason reason, Collection<ItemHint> hints) {
        super(PacketOpcodes.ItemAddHintNotify);
        setData(ItemAddHintNotify.newBuilder().setReason(reason.getValue()).addAllItemList(hints));
    }

    public PacketItemAddHintNotify(Collection<GameItem> items, ActionReason reason) {
        super(PacketOpcodes.ItemAddHintNotify);

        ItemAddHintNotify.Builder proto = ItemAddHintNotify.newBuilder().setReason(reason.getValue());

        for (GameItem item : items) {
            proto.addItemList(item.toItemHintProto());
        }

        this.setData(proto);
    }
}
