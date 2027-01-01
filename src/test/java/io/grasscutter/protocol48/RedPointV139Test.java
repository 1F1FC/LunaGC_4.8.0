package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.protobuf.DynamicMessage;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.data.excels.avatar.AvatarData;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.player.RedPointRecord;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.net.proto48.RedPointMessages48;
import emu.grasscutter.server.packet.send.PacketPlayerDataNotify;
import emu.grasscutter.server.packet.send.PacketPlayerStoreNotify;
import emu.grasscutter.server.packet.send.PacketStoreItemChangeNotify;
import emu.grasscutter.utils.Utils;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class RedPointV139Test {
    private static final String SCHEMA = "red-point-v139-4.8.pb";

    @BeforeAll
    static void init() {
        Grasscutter.getConfig();
    }

    @Test
    void clientCanUploadRecordChanges() throws Exception {
        assertEquals(26004, Protocol48.opcode("UpdateRedPointRecordNotify"));
        // Index 0 is implicit, word 2 has every bit set, and the last word 3 entry clears it.
        byte[] raw = HexFormat.of().parseHex("2a0210052a08080210ffffffff0f2a04080310012a0208033a03342e38");
        var payload = Protocol48.inbound("UpdateRedPointRecordNotify", raw);
        assertArrayEquals(raw, payload);
        assertEquals("4.8", field(parse(SCHEMA, "FBCOPGGPBPO", payload), 7));
        var update = RedPointMessages48.parseUpdate(payload).orElseThrow();
        assertEquals(new RedPointRecord("4.8", Map.of(0, 5, 2, -1, 3, 0)), update);
        var clear = RedPointMessages48.parseUpdate(new byte[] {42, 0}).orElseThrow();
        assertEquals(new RedPointRecord("", Map.of(0, 0)), clear);
    }

    @Test
    void loginCanInitializeClientRecordStorage() throws Exception {
        assertEquals(26291, Protocol48.opcode("RedPointRecordNotify"));
        var empty = Protocol48.outbound(RedPointMessages48.snapshot(new RedPointRecord("", Map.of())));
        assertEquals(26291, empty.getOpcode());
        assertEquals(0, empty.getData().length);
        var saved = new RedPointRecord("4.8", Map.of(0, Integer.MIN_VALUE, 2, -1, 3, 0));
        var packet = Protocol48.outbound(RedPointMessages48.snapshot(saved));
        var msg = parse(SCHEMA, "OEANEMKLMKJ", packet.getData());
        assertEquals("4.8", field(msg, 5));
        assertEquals(List.of(Integer.MIN_VALUE, 0, -1, 0), field(msg, 8));
        assertEquals(Map.of(), msg.getUnknownFields().asMap());
    }

    @Test
    void invalidOrPartialUpdatesCannotApplyAPrefix() {
        assertThrows(IOException.class, () -> RedPointMessages48.parseUpdate(new byte[] {42, 0, 42, 4, 8}));
        for (var hex : List.of("", "2a002a0608ffffffff0f", "2a002a06108080808010", "2a003a012f", "2800", "3801")) {
            var raw = HexFormat.of().parseHex(hex);
            assertTrue(assertDoesNotThrow(() -> RedPointMessages48.parseUpdate(raw)).isEmpty(), hex);
        }
    }

    @Test
    void clientCanSendItsVersionIndependently() throws Exception {
        var version = message(SCHEMA, "FBCOPGGPBPO");
        version.setField(version.getDescriptorForType().findFieldByNumber(7), "OSRELWin4.8");
        var raw = version.build().toByteArray();
        assertEquals(new RedPointRecord("OSRELWin4.8", Map.of()), RedPointMessages48.parseUpdate(raw).orElseThrow());
    }

    @Test
    void maximumSnapshotFitsOneFrameAndRejectsOutOfRangeUpdates() throws Exception {
        var words = new HashMap<Integer, Integer>();
        for (int i = 0; i < RedPointRecord.MAX_WORDS; i++) words.put(i, -1);
        var packet = RedPointMessages48.snapshot(new RedPointRecord("v".repeat(64), words));
        assertTrue(packet.build().length < 32 * 1024);
        var decoded = parse(SCHEMA, "OEANEMKLMKJ", packet.getData());
        var values = (List<?>) field(decoded, 8);
        assertEquals(RedPointRecord.MAX_WORDS, values.size());
        assertTrue(values.stream().allMatch(Integer.valueOf(-1)::equals));
        assertEquals(Map.of(4095, 0), RedPointMessages48.parseUpdate(
                HexFormat.of().parseHex("2a0308ff1f")).orElseThrow().words());
        assertTrue(RedPointMessages48.parseUpdate(HexFormat.of().parseHex("2a002a03088020")).isEmpty());
        assertTrue(RedPointMessages48.parseUpdate(new byte[65537]).isEmpty());
    }

    private static Avatar ownedAvatar(Player player, int id) throws Exception {
        var avatar = new Avatar() {
            @Override public void save() {}
        };
        set(avatar, Avatar.class, "avatarId", id);
        set(avatar, Avatar.class, "avatarData", new AvatarData());
        assertTrue(player.getAvatars().addAvatar(avatar));
        return avatar;
    }

    @Test
    void talentViewKeysSurviveNewAvatarsAndOutOfOrderReloads() throws Exception {
        var first = new Player();
        first.setUid(3333);
        var traveler = ownedAvatar(first, 10000007);
        assertEquals((3333L << 32) + 1, traveler.getGuid());
        long temporary = first.getNextGameGuid();
        var added = ownedAvatar(first, 10000003);
        assertNotEquals(temporary, added.getGuid());
        assertNotEquals(traveler.getGuid(), added.getGuid());
        var trial = new Avatar();
        set(trial, Avatar.class, "avatarId", added.getAvatarId());
        trial.setOwner(first);
        assertNotEquals(added.getGuid(), trial.getGuid());

        var next = new Player();
        next.setUid(first.getUid());
        var order = Player.class.getDeclaredField("avatarGuidOrder");
        order.setAccessible(true);
        set(next, Player.class, "avatarGuidOrder", order.get(first));
        var second = ownedAvatar(next, added.getAvatarId());
        assertEquals(added.getGuid(), second.getGuid());
        assertSame(second, next.getAvatars().getAvatarByGuid(added.getGuid()));
        assertEquals(traveler.getGuid(), ownedAvatar(next, traveler.getAvatarId()).getGuid());
        var anotherAccount = new Player();
        anotherAccount.setUid(3334);
        assertNotEquals(traveler.getGuid(), ownedAvatar(anotherAccount, traveler.getAvatarId()).getGuid());
    }

    @Test
    void loginCanRemoveNewFlagsOnRestoredInventoryBatches() throws Exception {
        assertEquals(25220, Protocol48.opcode("RemoveBagNewItemNotify"));
        var items = new InventorySnapshotV58Test().items(5_000);
        var owner = new Player();
        owner.setUid(3321);
        var restore = GameItem.class.getDeclaredMethod("restoreOwner", Player.class);
        restore.setAccessible(true);
        var expected = new HashSet<Long>();
        for (var item : items) {
            restore.invoke(item, owner);
            assertFalse(item.isNewItem());
            assertTrue(item.getGuid() > 0 && item.getGuid() <= 0xffff_ffffL);
            assertTrue(expected.add(item.getGuid()));
        }
        var live = new InventorySnapshotV58Test().items(1).get(0);
        live.setOwner(owner);
        live.checkIsNew(owner.getInventory());
        assertTrue(live.isNewItem());
        assertEquals(owner.getUid(), live.getGuid() >>> 32);
        items.add(live);
        var packets = PacketPlayerStoreNotify.inventoryPackets(items);
        assertInstanceOf(PacketPlayerStoreNotify.class, packets.get(0));
        assertTrue(packets.size() >= 5);
        var marked = new HashSet<Long>();
        int clearCount = 0;
        for (var packet : packets) {
            var wire = Protocol48.outbound(packet);
            assertTrue(wire.build().length <= 32 * 1024);
            if (wire.getOpcode() == 25220) {
                var clear = parse(SCHEMA, "MDIDKEAIOKN", wire.getData());
                for (Object value : (List<?>) field(clear, 7)) {
                    assertTrue(marked.remove(Integer.toUnsignedLong((Integer) value)));
                    clearCount++;
                }
                continue;
            }
            assertTrue(marked.isEmpty(), "Clear each restored batch before the next one");
            boolean initial = wire.getOpcode() == 935;
            if (!initial) assertInstanceOf(PacketStoreItemChangeNotify.class, packet);
            var store = parse("inventory-snapshot-v58-4.8.pb", initial ? "AOKOEMCABCH" : "FOGIHHJKLCM", wire.getData());
            for (Object entry : (List<?>) field(store, initial ? 14 : 8)) {
                long guid = (Long) field((DynamicMessage) entry, 2);
                if (guid != live.getGuid()) assertTrue(expected.remove(guid));
                if (!initial) assertTrue(marked.add(guid));
            }
        }
        assertTrue(expected.isEmpty());
        assertTrue(clearCount > 0);
        assertEquals(Set.of(live.getGuid()), marked);
    }

    @Test
    void separateMaterialIndicatorsUseTheInitialSnapshotEvenWhenStoredLast() throws Exception {
        var items = new InventorySnapshotV58Test().items(4_000);
        var gson = new Gson();
        var special = new HashSet<Long>();
        for (String fields : List.of(
                "\"materialType\":\"MATERIAL_CHEST\"",
                "\"materialType\":\"MATERIAL_WIDGET\"",
                "\"materialType\":\"MATERIAL_FURNITURE_FORMULA\"",
                "\"materialType\":\"MATERIAL_FURNITURE_SUITE_FORMULA\"",
                "\"materialType\":\"MATERIAL_REMUS_MUSIC_BOX\"",
                "\"materialType\":\"MATERIAL_QUEST\",\"itemUse\":[{\"useOp\":\"ITEM_USE_COMBINE_ITEM\"}]")) {
            var data = gson.fromJson("{\"id\":101501,\"itemType\":\"ITEM_MATERIAL\"," + fields + "}", ItemData.class);
            var item = new GameItem(data);
            long guid = items.size() + 1;
            set(item, GameItem.class, "guid", guid);
            special.add(guid);
            items.add(item);
        }
        var packets = PacketPlayerStoreNotify.inventoryPackets(items);
        var initial = parse("inventory-snapshot-v58-4.8.pb", "AOKOEMCABCH", Protocol48.outbound(packets.get(0)).getData());
        for (Object entry : (List<?>) field(initial, 14)) special.remove(field((DynamicMessage) entry, 2));
        assertTrue(special.isEmpty());
    }

    @Test
    void sameDayLoginIsNotAnnouncedAsFirstLoginAgain() throws Exception {
        var player = new Player();
        player.setNickname("test");
        player.setLastDailyReset(Utils.getCurrentSeconds());
        var data = Protocol48.outbound(new PacketPlayerDataNotify(player));
        assertFalse(UnknownFieldSet.parseFrom(data.getData()).hasField(8));
        player.setLastDailyReset(0);
        var first = Protocol48.outbound(new PacketPlayerDataNotify(player));
        assertEquals(List.of(1L), UnknownFieldSet.parseFrom(first.getData()).getField(8).getVarintList());
        player.setLastDailyReset(Utils.getCurrentSeconds());
        var afterReset = Protocol48.outbound(new PacketPlayerDataNotify(player, true));
        assertEquals(List.of(1L), UnknownFieldSet.parseFrom(afterReset.getData()).getField(8).getVarintList());
    }
}
