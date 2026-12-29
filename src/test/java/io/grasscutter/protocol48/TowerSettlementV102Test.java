package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.data.excels.dungeon.DungeonData;
import emu.grasscutter.game.dungeons.DungeonEndStats;
import emu.grasscutter.game.dungeons.dungeon_results.BaseDungeonResult;
import emu.grasscutter.game.dungeons.dungeon_results.BaseDungeonResult.DungeonEndReason;
import emu.grasscutter.net.proto.DungeonSettleNotifyOuterClass.DungeonSettleNotify;
import emu.grasscutter.net.proto.ParamListOuterClass.ParamList;
import emu.grasscutter.net.proto.TowerLevelEndNotifyOuterClass.TowerLevelEndNotify;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.PacketDungeonSettleNotify;
import java.util.*;
import org.junit.jupiter.api.Test;

/** Native envelope is the network entry point; the tower result is its oneof payload. */
class TowerSettlementV102Test {
    static final String SCHEMA = "tower-settlement-v102-4.8.pb";

    @Test
    void packetUsesTheNativeEnvelopeCommandAndOneofWireVector() throws Exception {
        var data = new Gson().fromJson("{\"id\":3310}", DungeonData.class);
        var result =
                new BaseDungeonResult(data, new DungeonEndStats(8, 42, 0, DungeonEndReason.COMPLETED)) {
                    @Override
                    public int getCloseTime() {
                        return 123;
                    }

                    @Override
                    protected void onProto(DungeonSettleNotify.Builder builder) {
                        builder.setTowerLevelEndNotify(
                                TowerLevelEndNotify.newBuilder().setIsSuccess(true).setContinueState(1));
                    }
                };
        var wire = Protocol48.outbound(new PacketDungeonSettleNotify(result));
        assertNotNull(wire, "DungeonSettleNotify must have an outbound mapping");
        assertEquals(1764, wire.getOpcode());
        assertEquals(1764, Protocol48.opcode("DungeonSettleNotify"));
        // Independent native vector: dungeon tag3=3310, result tag5=1,
        // close tag6=123, success tag10=true, oneof tag1767={tag1=true, tag6=1}.
        assertEquals(
                UnknownFieldSet.parseFrom(HexFormat.of().parseHex("18ee192801307b5001ba6e0408013001")),
                UnknownFieldSet.parseFrom(wire.getData()));
        var envelope = parse(SCHEMA, "EAMKOKICMOO", wire.getData());
        assertTrue(envelope.getUnknownFields().asMap().isEmpty());
        var detail = envelope.getDescriptorForType().findFieldByNumber(1767);
        assertEquals(detail, envelope.getOneofFieldDescriptor(detail.getContainingOneof()));
        var tower = (DynamicMessage) envelope.getField(detail);
        assertTrue(tower.getUnknownFields().asMap().isEmpty());
        assertEquals(true, field(tower, 1));
        assertEquals(1, field(tower, 6));
    }

    @Test
    void nativeCommonFieldsAndSettleShowMapRetainTheirOwnLayouts() throws Exception {
        var legacy =
                DungeonSettleNotify.newBuilder()
                        .setDungeonId(3410)
                        .setResult(3)
                        .setUseTime(197)
                        .setCloseTime(123456)
                        .addFailCondList(7)
                        .addFailCondList(130)
                        .putSettleShow(1, ParamList.newBuilder().addParamList(1).addParamList(197).build())
                        .putSettleShow(2, ParamList.newBuilder().addParamList(2).addParamList(8).build())
                        .setTowerLevelEndNotify(TowerLevelEndNotify.newBuilder().setContinueState(0))
                        .build();
        var nativeBytes = Protocol48.outbound("DungeonSettleNotify", legacy.toByteArray());
        var envelope = parse(SCHEMA, "EAMKOKICMOO", nativeBytes);
        assertTrue(envelope.getUnknownFields().asMap().isEmpty());
        assertEquals(List.of(7, 130), field(envelope, 1));
        assertEquals(197, field(envelope, 2));
        assertEquals(3410, field(envelope, 3));
        assertEquals(3, field(envelope, 5));
        assertEquals(123456, field(envelope, 6));
        assertEquals(false, field(envelope, 10));
        var values = new HashMap<Integer, Object>();
        for (var entry : (List<?>) field(envelope, 11)) {
            var mapEntry = (Message) entry;
            var value = (Message) field(mapEntry, 2);
            assertTrue(value.getUnknownFields().asMap().isEmpty());
            values.put((Integer) field(mapEntry, 1), field(value, 1));
        }
        assertEquals(Map.of(1, List.of(1, 197), 2, List.of(2, 8)), values);
        var detail = envelope.getDescriptorForType().findFieldByNumber(1767);
        assertEquals(detail, envelope.getOneofFieldDescriptor(detail.getContainingOneof()));
    }
}
