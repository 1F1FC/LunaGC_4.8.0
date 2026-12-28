package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.packet.PacketOpcodes;
import emu.grasscutter.net.proto.PushTipsAllDataNotifyOuterClass.PushTipsAllDataNotify;
import emu.grasscutter.net.proto.PushTipsDataOuterClass.PushTipsData;

public final class PacketPushTipsAllDataNotify extends BasePacket {
    public PacketPushTipsAllDataNotify(Iterable<PushTipsData> tips) {
        super(PacketOpcodes.PushTipsAllDataNotify, true);
        setData(PushTipsAllDataNotify.newBuilder().addAllPushTipsList(tips));
    }
}
