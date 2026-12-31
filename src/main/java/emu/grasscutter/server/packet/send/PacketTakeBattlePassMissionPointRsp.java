package emu.grasscutter.server.packet.send;

import emu.grasscutter.net.packet.*;

public class PacketTakeBattlePassMissionPointRsp extends BasePacket {
    public PacketTakeBattlePassMissionPointRsp() {
        this(java.util.List.of());
    }

    public PacketTakeBattlePassMissionPointRsp(java.util.Collection<Integer> ids) {
        super(PacketOpcodes.TakeBattlePassMissionPointRsp);
        setData(
                emu.grasscutter.net.proto.TakeBattlePassMissionPointRspOuterClass
                        .TakeBattlePassMissionPointRsp.newBuilder()
                        .setRetcode(ids.isEmpty() ? emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_FAIL_VALUE : 0)
                        .addAllMissionIdList(ids));
    }
}
