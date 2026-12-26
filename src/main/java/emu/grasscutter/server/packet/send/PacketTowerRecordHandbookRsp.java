package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.TowerRecordHandbookRspOuterClass.TowerRecordHandbookRsp;

public class PacketTowerRecordHandbookRsp extends BasePacket {
    public PacketTowerRecordHandbookRsp() {
        super(PacketOpcodes.TowerRecordHandbookRsp);
        // The existing save format has no per-schedule combat history to report.
        setData(TowerRecordHandbookRsp.newBuilder());
    }
}
