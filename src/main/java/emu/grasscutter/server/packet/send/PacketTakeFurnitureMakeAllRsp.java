package emu.grasscutter.server.packet.send;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.FurnitureMakeDataOuterClass.FurnitureMakeData;
import emu.grasscutter.net.proto.FurnitureMakeSlotOuterClass.FurnitureMakeSlot;
import emu.grasscutter.net.proto.ItemParamOuterClass.ItemParam;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import java.util.List;

/** Use the same model fields as the single-slot result, with a repeated make ID. */
public final class PacketTakeFurnitureMakeAllRsp extends BasePacket {
    public PacketTakeFurnitureMakeAllRsp(Retcode result, List<Integer> ids, List<ItemParam> items,
            List<FurnitureMakeData> queue) {
        super(1);
        var output = UnknownFieldSet.Field.newBuilder();
        items.forEach(item -> output.addLengthDelimited(item.toByteString()));
        var recipes = UnknownFieldSet.Field.newBuilder();
        ids.forEach(id -> recipes.addVarint(id));
        var slot = FurnitureMakeSlot.newBuilder().addAllFurnitureMakeDataList(queue).build();
        setData(UnknownFieldSet.newBuilder()
                .addField(3, UnknownFieldSet.Field.newBuilder().addLengthDelimited(slot.toByteString()).build())
                .addField(6, output.build())
                .addField(7, UnknownFieldSet.Field.newBuilder().addVarint(result.getNumber()).build())
                .addField(13, recipes.build()).build().toByteArray());
    }
}
