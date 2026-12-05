package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.*;
import emu.grasscutter.net.proto.AllWidgetDataNotifyOuterClass.AllWidgetDataNotify;
import java.util.List;

public class PacketAllWidgetDataNotify extends BasePacket {

    public PacketAllWidgetDataNotify(Player player) {
        super(PacketOpcodes.AllWidgetDataNotify);

        // TODO: Implement this

        AllWidgetDataNotify.Builder proto =
                AllWidgetDataNotify.newBuilder()
                        .addAllBackgroundActiveWidgetList(player.getBackgroundActiveWidgetList())
                        // If you want to implement this, feel free to do so. :)
                        .setLunchBoxData(player.getLunchBoxData())
                        // Maybe it's a little difficult, or it makes you upset :(
                        .addAllOneoffGatherPointDetectorDataList(List.of())
                        // So, goodbye, and hopefully sometime in the future o(*￣▽￣*)ブ
                        .addAllCoolDownGroupDataList(List.of())
                        // I'll see your PR with a title that says (・∀・(・∀・(・∀・*)
                        .addAllAnchorPointList(List.of())
                        // "Complete implementation of widget functionality" b（￣▽￣）d
                        .addAllClientCollectorDataList(List.of())
                        // Good luck, my boy.
                        .addAllNormalCoolDownDataList(List.of());

        proto.addAllSlotList(player.getWidgetSlots());

        AllWidgetDataNotify protoData = proto.build();

        this.setData(protoData);
    }
}
