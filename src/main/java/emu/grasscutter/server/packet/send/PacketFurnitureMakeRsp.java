package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.home.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.*;

public class PacketFurnitureMakeRsp extends BasePacket {

    public PacketFurnitureMakeRsp(GameHome home) {
        super(PacketOpcodes.FurnitureMakeRsp);

        var proto = FurnitureMakeRspOuterClass.FurnitureMakeRsp.newBuilder();

        if (home == null) {
            setData(proto.setRetcode(RetcodeOuterClass.Retcode.RET_FAIL_VALUE));
            return;
        }
        proto.setFurnitureMakeSlot(
                FurnitureMakeSlotOuterClass.FurnitureMakeSlot.newBuilder()
                        .addAllFurnitureMakeDataList(
                                home.getFurnitureMakeSlotItemList().stream()
                                        .map(FurnitureMakeSlotItem::toProto)
                                        .toList())
                        .build());

        this.setData(proto);
    }
}
