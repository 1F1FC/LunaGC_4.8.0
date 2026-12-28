package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.packet.PacketOpcodes;
import emu.grasscutter.net.proto.AranaraCollectionDataNotifyOuterClass.AranaraCollectionDataNotify;
import emu.grasscutter.net.proto.AranaraCollectionStateOuterClass.AranaraCollectionState;
import emu.grasscutter.net.proto.AranaraCollectionSuiteOuterClass.AranaraCollectionSuite;
import java.util.Map;

public final class PacketAranaraCollectionDataNotify extends BasePacket {
    public PacketAranaraCollectionDataNotify(Map<Integer, AranaraCollectionState> photos) {
        super(PacketOpcodes.AranaraCollectionDataNotify, true);
        var suite = AranaraCollectionSuite.newBuilder().setCollectionType(1);
        photos.forEach(suite::putCollectionIdStateMap);
        setData(AranaraCollectionDataNotify.newBuilder().addCollectionSuiteList(suite));
    }
}
