package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.*;
import emu.grasscutter.net.proto.AllWidgetDataNotifyOuterClass.AllWidgetDataNotify;
import java.util.List;

public class PacketAllWidgetDataNotify extends BasePacket {

    public PacketAllWidgetDataNotify(Player player) {
        super(PacketOpcodes.AllWidgetDataNotify);

        AllWidgetDataNotify.Builder proto =
                AllWidgetDataNotify.newBuilder()
                        .addAllBackgroundActiveWidgetList(player.getBackgroundActiveWidgetList())
                        .setLunchBoxData(player.getLunchBoxData())
                        .addAllOneoffGatherPointDetectorDataList(List.of())
                        .addAllCoolDownGroupDataList(List.of())
                        .addAllAnchorPointList(player.getPortableAnchorData())
                        .addAllClientCollectorDataList(List.of())
                        .addAllNormalCoolDownDataList(List.of());

        proto.addAllSlotList(player.getWidgetSlots());

        AllWidgetDataNotify protoData = proto.build();

        this.setData(protoData);
    }
}
