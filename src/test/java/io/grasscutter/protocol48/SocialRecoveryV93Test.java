package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.game.chat.ChatSystem;
import emu.grasscutter.game.friends.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.*;
import emu.grasscutter.utils.Utils;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Native wire -> production registry -> saved relationship state -> native wire. */
class SocialRecoveryV93Test {
    static final String SCHEMA = "social-v93-4.8.pb";
    static final Gson GSON =
            new GsonBuilder()
                    .setExclusionStrategies(
                            new ExclusionStrategy() {
                                public boolean shouldSkipClass(Class<?> type) {
                                    return false;
                                }

                                public boolean shouldSkipField(FieldAttributes field) {
                                    return field.getAnnotation(dev.morphia.annotations.Transient.class) != null;
                                }
                            })
                    .create();

    static class Store {
        final Map<Integer, Map<Integer, String>> rows = new HashMap<>();
        int writes;

        SavedFriend read(int owner, int friend) {
            String json = rows.getOrDefault(owner, Map.of()).get(friend);
            if (json == null) return null;
            var row = GSON.fromJson(json, SavedFriend.class);
            row.store = this;
            return row;
        }
    }

    static class SavedFriend extends Friendship {
        transient Store store;

        SavedFriend(Player owner, Player friend, Player asker, Store store) {
            super(owner, friend, asker);
            this.store = store;
        }

        SavedFriend(Player owner, int uid, Store store) {
            super(owner, uid);
            this.store = store;
        }

        @Override
        public void save() {
            store
                    .rows
                    .computeIfAbsent(getOwnerId(), ignored -> new HashMap<>())
                    .put(getFriendId(), GSON.toJson(this, Friendship.class));
            store.writes++;
        }

        @Override
        public void delete() {
            store.rows.computeIfAbsent(getOwnerId(), ignored -> new HashMap<>()).remove(getFriendId());
        }
    }

    static class SavedFriends extends SocialProtocolV85Test.MemoryFriends {
        final Store store;

        SavedFriends(Player player, Store store) {
            super(player);
            this.store = store;
        }

        @Override
        protected List<Friendship> getStoredFriendships() {
            var rows = new ArrayList<Friendship>();
            for (int uid : store.rows.getOrDefault(getPlayer().getUid(), Map.of()).keySet()) {
                rows.add(store.read(getPlayer().getUid(), uid));
            }
            return rows;
        }

        @Override
        protected Friendship createFriendship(Player owner, Player friend, Player asker) {
            return new SavedFriend(owner, friend, asker, store);
        }

        @Override
        protected Friendship createServerFriendship() {
            return new SavedFriend(getPlayer(), 99, store);
        }

        @Override
        protected Friendship getReverseFriendship(Friendship friendship) {
            return store.read(friendship.getFriendId(), friendship.getOwnerId());
        }
    }

    SocialProtocolV85Test fixture;
    SocialProtocolV85Test.MemoryPlayer alice, bob;
    Store store;

    @BeforeEach
    void setup() throws Exception {
        fixture = new SocialProtocolV85Test();
        fixture.setup();
        alice = fixture.alice;
        bob = fixture.bob;
        store = new Store();
        alice.realFriends = new SavedFriends(alice, store);
        bob.realFriends = new SavedFriends(bob, store);
    }

    @AfterEach
    void restore() throws Exception {
        fixture.restore();
    }

    void request(SocialProtocolV85Test.MemoryPlayer player, int cmd, DynamicMessage.Builder body) {
        fixture.router.handle(player.session, cmd, new byte[0], body.build().toByteArray());
    }

    DynamicMessage reply(
            SocialProtocolV85Test.MemoryPlayer player, Class<?> type, int cmd, String raw)
            throws Exception {
        var packet = player.packets.stream().filter(type::isInstance).reduce((a, b) -> b).orElseThrow();
        var wire = Protocol48.outbound(packet);
        assertNotNull(wire);
        assertEquals(cmd, wire.getOpcode());
        var result = parse(SCHEMA, raw, wire.getData());
        assertTrue(result.getUnknownFields().asMap().isEmpty());
        return result;
    }

    void friends() {
        alice.getFriendsList().sendFriendRequest(bob.uid);
        bob.getFriendsList()
                .handleFriendRequest(
                        alice.uid,
                        emu.grasscutter.net.proto.DealAddFriendResultTypeOuterClass.DealAddFriendResultType
                                .DEAL_ADD_FRIEND_RESULT_TYPE_ACCEPT);
        assertTrue(alice.getFriendsList().isFriendsWith(bob.uid));
        alice.packets.clear();
        bob.packets.clear();
    }

    void remark(int uid, String text) throws Exception {
        var body = message(SCHEMA, "POMHDFOBLNI", 11, uid);
        body.setField(body.getDescriptorForType().findFieldByNumber(15), text);
        request(alice, 8725, body);
    }

    void block(SocialProtocolV85Test.MemoryPlayer player, int uid) throws Exception {
        request(player, 20201, message(SCHEMA, "GOGGFCBGGJF", 11, uid));
    }

    void reload(SocialProtocolV85Test.MemoryPlayer player) {
        player.realFriends = new SavedFriends(player, store);
        player.getFriendsList().loadFromDatabase();
    }

    @Test
    void remarkAcknowledgesAndSurvivesReloadWithUnicodeAndOwnerPrivacy() throws Exception {
        friends();
        remark(bob.uid, "好友测试😀");
        var ack = reply(alice, PacketSetFriendRemarkNameRsp.class, 8145, "GMEIBPHEOLF");
        assertEquals(0, field(ack, 8));
        assertEquals(bob.uid, field(ack, 10));
        assertEquals("好友测试😀", field(ack, 14));
        assertEquals(false, field(ack, 9));
        reload(alice);
        var list = Protocol48.outbound(new PacketGetPlayerFriendListRsp(alice));
        var parsed = parse(SCHEMA, "FBGIFADHFLK", list.getData());
        var brief =
                ((List<?>) field(parsed, 11))
                        .stream()
                                .map(Message.class::cast)
                                .filter(x -> field(x, 1).equals(bob.uid))
                                .findFirst()
                                .orElseThrow();
        assertEquals("好友测试😀", field(brief, 17));
        assertEquals("", bob.getFriendsList().getRemarkName(alice.uid));
        assertEquals("好友测试😀", store.read(alice.uid, bob.uid).getRemarkName());
    }

    @Test
    void clearingRemarkReturnsClearFlagAndSavesEmptyString() throws Exception {
        friends();
        remark(bob.uid, "old");
        remark(bob.uid, "");
        reload(alice);
        var ack = reply(alice, PacketSetFriendRemarkNameRsp.class, 8145, "GMEIBPHEOLF");
        assertEquals(true, field(ack, 9));
        assertEquals("", field(ack, 14));
        assertEquals("", alice.getFriendsList().getRemarkName(bob.uid));
    }

    @Test
    void virtualConsoleRemarkSurvivesReloadWithoutDuplicatingFriend() throws Exception {
        remark(99, "控制台");
        reload(alice);
        var wire = Protocol48.outbound(new PacketGetPlayerFriendListRsp(alice));
        var list = (List<?>) field(parse(SCHEMA, "FBGIFADHFLK", wire.getData()), 11);
        assertEquals(1, list.size());
        assertEquals("控制台", field((Message) list.get(0), 17));
    }

    @Test
    void remarkRejectsNonFriendAndExcessiveLengthWithoutWriting() throws Exception {
        remark(bob.uid, "test");
        assertEquals(
                7008, field(reply(alice, PacketSetFriendRemarkNameRsp.class, 8145, "GMEIBPHEOLF"), 8));
        assertEquals(0, store.writes);
        friends();
        int before = store.writes;
        remark(bob.uid, "12345678901");
        assertEquals(
                7029, field(reply(alice, PacketSetFriendRemarkNameRsp.class, 8145, "GMEIBPHEOLF"), 8));
        assertEquals(before, store.writes);
    }

    @Test
    void blacklistRemovesFriendBothWaysAndListSurvivesReloadAndUnblock() throws Exception {
        friends();
        block(alice, bob.uid);
        var ack = reply(alice, PacketAddBlacklistRsp.class, 25748, "GPODPNAIAKL");
        assertEquals(0, field(ack, 2));
        assertEquals(bob.uid, field((Message) field(ack, 10), 1));
        assertFalse(alice.getFriendsList().isFriendsWith(bob.uid));
        assertFalse(bob.getFriendsList().isFriendsWith(alice.uid));
        assertTrue(bob.packets.stream().anyMatch(PacketDeleteFriendNotify.class::isInstance));
        assertFalse(bob.getFriendsList().isBlocking(alice.uid));
        reload(alice);
        reload(bob);
        request(alice, 22479, message(SCHEMA, "FOCFMPAAFJH"));
        var list = reply(alice, PacketGetPlayerBlacklistRsp.class, 29003, "NABCMLKKCEA");
        assertEquals(0, field(list, 10));
        assertEquals(1, ((List<?>) field(list, 14)).size());
        assertEquals(bob.uid, field((Message) ((List<?>) field(list, 14)).get(0), 1));
        request(alice, 28289, message(SCHEMA, "LNBMLFBALGM", 1, bob.uid));
        var removed = reply(alice, PacketRemoveBlacklistRsp.class, 4566, "LNIDAMIIEDG");
        assertEquals(0, field(removed, 9));
        assertEquals(bob.uid, field(removed, 3));
        reload(alice);
        assertFalse(alice.getFriendsList().isBlocking(bob.uid));
        assertTrue(alice.getFriendsList().getBlacklistSnapshot().isEmpty());
        assertFalse(alice.getFriendsList().isFriendsWith(bob.uid));
    }

    @Test
    void blacklistingAnOfflineFriendRemovesThePersistedReverseFriendship() throws Exception {
        friends();
        bob.online = false;
        block(alice, bob.uid);
        assertTrue(store.read(alice.uid, bob.uid).isBlacklisted());
        assertNull(store.read(bob.uid, alice.uid));
        bob.online = true;
        reload(bob);
        assertFalse(bob.getFriendsList().isFriendsWith(alice.uid));
        assertTrue(bob.getFriendsList().getPendingFriendsSnapshot().isEmpty());
    }

    @Test
    void emptyBlacklistHasRealRoutedResponse() throws Exception {
        request(alice, 22479, message(SCHEMA, "FOCFMPAAFJH"));
        var list = reply(alice, PacketGetPlayerBlacklistRsp.class, 29003, "NABCMLKKCEA");
        assertEquals(0, field(list, 10));
        assertTrue(((List<?>) field(list, 14)).isEmpty());
    }

    @Test
    void blockingCancelsBothPendingRequests() throws Exception {
        alice.getFriendsList().sendFriendRequest(bob.uid);
        block(alice, bob.uid);
        assertTrue(alice.getFriendsList().getPendingFriendsSnapshot().isEmpty());
        assertTrue(bob.getFriendsList().getPendingFriendsSnapshot().isEmpty());
        reload(alice);
        reload(bob);
        assertTrue(alice.getFriendsList().isBlocking(bob.uid));
        assertTrue(bob.getFriendsList().getPendingFriendsSnapshot().isEmpty());
    }

    @Test
    void repeatedBlockAndUnblockAndInvalidTargetsReturnExplicitErrors() throws Exception {
        block(alice, alice.uid);
        assertEquals(7010, field(reply(alice, PacketAddBlacklistRsp.class, 25748, "GPODPNAIAKL"), 2));
        block(alice, 99);
        assertEquals(7002, field(reply(alice, PacketAddBlacklistRsp.class, 25748, "GPODPNAIAKL"), 2));
        assertEquals(0, store.writes);
        block(alice, bob.uid);
        int before = store.writes;
        block(alice, bob.uid);
        assertEquals(7015, field(reply(alice, PacketAddBlacklistRsp.class, 25748, "GPODPNAIAKL"), 2));
        assertEquals(before, store.writes);
        request(alice, 28289, message(SCHEMA, "LNBMLFBALGM", 1, 123));
        assertEquals(7018, field(reply(alice, PacketRemoveBlacklistRsp.class, 4566, "LNIDAMIIEDG"), 9));
    }

    @Test
    void reciprocalBlacklistSurvivesRemovingOneDirection() throws Exception {
        block(alice, bob.uid);
        block(bob, alice.uid);
        reload(alice);
        reload(bob);
        request(alice, 28289, message(SCHEMA, "LNBMLFBALGM", 1, bob.uid));
        reload(bob);
        assertTrue(bob.getFriendsList().isBlocking(alice.uid));
        assertFalse(alice.getFriendsList().isBlocking(bob.uid));
    }

    @Test
    void blockedPlayersCannotRequestFriendshipInEitherDirection() throws Exception {
        block(alice, bob.uid);
        alice.packets.clear();
        bob.packets.clear();
        alice.getFriendsList().sendFriendRequest(bob.uid);
        assertEquals(7019, field(reply(alice, PacketAskAddFriendRsp.class, 8382, "OKILLOGAGIL"), 9));
        bob.getFriendsList().sendFriendRequest(alice.uid);
        assertEquals(7020, field(reply(bob, PacketAskAddFriendRsp.class, 8382, "OKILLOGAGIL"), 9));
        assertTrue(alice.getFriendsList().getPendingFriendsSnapshot().isEmpty());
        assertTrue(bob.getFriendsList().getPendingFriendsSnapshot().isEmpty());
    }

    @Test
    void offlineBlacklistIsLoadedWhenFriendRequestArrives() throws Exception {
        block(alice, bob.uid);
        alice.online = false;
        alice.realFriends = new SavedFriends(alice, store);
        assertFalse(alice.getFriendsList().hasLoaded());
        bob.getFriendsList().sendFriendRequest(alice.uid);
        assertFalse(alice.getFriendsList().hasLoaded());
        assertEquals(7020, field(reply(bob, PacketAskAddFriendRsp.class, 8382, "OKILLOGAGIL"), 9));
    }

    @Test
    void blockedTextAndEmotesAreNotDelivered() throws Exception {
        block(alice, bob.uid);
        alice.packets.clear();
        bob.packets.clear();
        var chat = new ChatSystem(fixture.server);
        chat.sendPrivateMessage(bob, alice.uid, "hello");
        chat.sendPrivateMessage(bob, alice.uid, 1);
        chat.sendPrivateMessage(alice, bob.uid, "hello");
        chat.sendPrivateMessage(alice, bob.uid, 1);
        assertTrue(alice.packets.isEmpty());
        assertTrue(bob.packets.isEmpty());
    }

    @Test
    void blockedWorldJoinAndEarlierPendingApprovalAreRejected() throws Exception {
        fixture.server.getMultiplayerSystem().applyEnterMp(bob, alice.uid);
        assertTrue(alice.requests.containsKey(bob.uid));
        block(alice, bob.uid);
        alice.packets.clear();
        bob.packets.clear();
        fixture.server.getMultiplayerSystem().applyEnterMpReply(alice, bob.uid, true);
        assertFalse(alice.requests.containsKey(bob.uid));
        var result = reply(bob, PacketPlayerApplyEnterMpResultNotify.class, 26832, "BFDFJDFJFCJ");
        assertEquals(false, field(result, 4));
        assertEquals(7, ((Descriptors.EnumValueDescriptor) field(result, 5)).getNumber());
        bob.packets.clear();
        fixture.server.getMultiplayerSystem().applyEnterMp(bob, alice.uid);
        assertFalse(alice.requests.containsKey(bob.uid));
        result = reply(bob, PacketPlayerApplyEnterMpResultNotify.class, 26832, "BFDFJDFJFCJ");
        assertEquals(7, ((Descriptors.EnumValueDescriptor) field(result, 5)).getNumber());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 3, 31})
    void repeatedOfflineProfileReadsPreserveNativeLastActiveTimeAndDays(int days) throws Exception {
        friends();
        bob.online = false;
        int timestamp = Utils.getCurrentSeconds() - days * 86400 - 120;
        set(bob.getProfile(), PlayerProfile.class, "lastActiveTime", timestamp);
        var friendship = alice.getFriendsList().getFriendsSnapshot().get(0);
        // Deliberately give the relationship a stale snapshot: the saved player profile wins.
        set(
                friendship,
                Friendship.class,
                "profile",
                GSON.fromJson(GSON.toJson(bob.getProfile()), PlayerProfile.class));
        set(friendship.getFriendProfile(), PlayerProfile.class, "lastActiveTime", timestamp - 86400);
        for (int i = 0; i < 3; i++) {
            assertNull(friendship.getFriendProfile().getPlayer());
            var brief = friendship.toProto();
            var nativeBrief =
                    parse(SCHEMA, "PIGCPHDODCO", Protocol48.outbound("FriendBrief", brief.toByteArray()));
            assertEquals(timestamp, field(nativeBrief, 12));
            assertEquals(days, field(nativeBrief, 8));
            assertEquals(0, ((Descriptors.EnumValueDescriptor) field(nativeBrief, 7)).getNumber());
            assertEquals(timestamp, bob.getProfile().getLastActiveTime());
        }
    }

    @Test
    void onlineFriendIsOnlineAndFutureTimestampDoesNotUnderflow() throws Exception {
        friends();
        var brief = alice.getFriendsList().getFriendsSnapshot().get(0).toProto();
        assertEquals(1, brief.getOnlineStateValue());
        assertTrue(Math.abs(Utils.getCurrentSeconds() - brief.getLastActiveTime()) < 3);
        assertEquals(0, brief.getParam());
        bob.online = false;
        set(bob.getProfile(), PlayerProfile.class, "lastActiveTime", Utils.getCurrentSeconds() + 3600);
        assertEquals(0, bob.getProfile().getDaysSinceLogin());
    }
}
