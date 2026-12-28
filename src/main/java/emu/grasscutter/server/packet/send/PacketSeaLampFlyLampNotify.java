package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.entity.EntityXiaoLantern;
import emu.grasscutter.game.world.Position;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.SeaLampFlyLampNotifyOuterClass.SeaLampFlyLampNotify;

public class PacketSeaLampFlyLampNotify extends BasePacket {
    public PacketSeaLampFlyLampNotify(Position pos, int param) {
        super(PacketOpcodes.SeaLampFlyLampNotify);
        setData(
                SeaLampFlyLampNotify.newBuilder()
                        .setItemId(EntityXiaoLantern.ITEM_ID)
                        .setItemNum(1)
                        .setPos(pos.toProto())
                        .setParam(param));
    }
}
