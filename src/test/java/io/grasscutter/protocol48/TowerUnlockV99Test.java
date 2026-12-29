package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.DynamicMessage;
import emu.grasscutter.game.tower.*;
import emu.grasscutter.server.packet.send.*;
import java.util.*;
import org.junit.jupiter.api.Test;

/** Exercises login initialization without relying on a later TowerAllDataReq from the client. */
class TowerUnlockV99Test extends TowerRecoveryV94Test {
    @Test
    void loginProvidesTheNativeFloorRecordsBeforeAnyEntranceRequest() throws Exception {
        player.manager.onPlayerLogin();
        assertEquals(2, player.packets.size());
        assertInstanceOf(PacketTowerBriefDataNotify.class, player.packets.get(0));
        assertInstanceOf(PacketTowerAllDataRsp.class, player.packets.get(1));
        var response = reply(player.packets.get(1), 29293, "JJCGFAIFFAJ");
        var records = (List<DynamicMessage>) field(response, 1);
        assertEquals(1, records.size());
        assertEquals(1001, field(records.get(0), 4));
        assertEquals(List.of(), field(records.get(0), 1));
        assertEquals(false, field(response, 8));
        assertEquals(false, field(response, 5));
        assertEquals(0, player.saves);
        assertEquals(true, field(open(true), 5));
    }

    @Test
    void loginRepairsMissingEntranceWithoutErasingLaterStarsOrRewards() throws Exception {
        player.data = JSON.fromJson("{\"recordMap\":{}}", TowerData.class);
        var later = new TowerLevelRecord(1008).setLevelStars(22, 3).setLevelStars(23, 3);
        later.setFloorStarRewardProgress(3);
        player.manager.getRecordMap().put(1008, later);
        player.manager.getRecordMap().remove(1001);
        player.manager.onPlayerLogin();
        var response = reply(player.packets.get(1), 29293, "JJCGFAIFFAJ");
        var records = (List<DynamicMessage>) field(response, 1);
        assertEquals(
                Set.of(1001, 1008),
                new HashSet<>(records.stream().map(row -> (Integer) field(row, 4)).toList()));
        assertSame(later, player.manager.getRecordMap().get(1008));
        assertEquals(6, later.getStarCount());
        assertEquals(3, later.getFloorStarRewardProgress());
        assertEquals(true, field(response, 8));
        assertEquals(0, player.saves);
    }

    @Test
    void everyConfiguredFloorHasAnOpenTimeButNoInventedCompletionRecord() throws Exception {
        var response = open(false);
        var times = (List<DynamicMessage>) field(response, 12);
        assertEquals(12, times.size());
        assertEquals(
                new HashSet<>(system.getAllFloors()),
                new HashSet<>(times.stream().map(row -> (Integer) field(row, 1)).toList()));
        long now = System.currentTimeMillis() / 1000;
        for (var time : times) {
            long value = Integer.toUnsignedLong((Integer) field(time, 2));
            assertTrue(value > 0 && value < now);
        }
        assertEquals(Set.of(1001), player.manager.getRecordMap().keySet());
        assertTrue(player.manager.getRecordMap().get(1001).getPassedLevelMap().isEmpty());
    }
}
