package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.packet.PacketOpcodes;
import emu.grasscutter.net.proto.PushTipsChangeNotifyOuterClass.PushTipsChangeNotify;
import emu.grasscutter.net.proto.PushTipsDataOuterClass.PushTipsData;

public final class PacketPushTipsChangeNotify extends BasePacket {
    public PacketPushTipsChangeNotify(Iterable<PushTipsData> tips) {
        super(PacketOpcodes.PushTipsChangeNotify, true);
        setData(PushTipsChangeNotify.newBuilder().addAllPushTipsList(tips));
    }
}
