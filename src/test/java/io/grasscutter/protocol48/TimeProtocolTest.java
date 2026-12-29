package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.command.CommandMap;
import emu.grasscutter.command.commands.TimeCommand;
import emu.grasscutter.game.Account;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.quest.QuestManager;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.SkipPlayerGameTimeReqOuterClass.SkipPlayerGameTimeReq;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.send.PacketSkipPlayerGameTimeRsp;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import sun.misc.Unsafe;

class TimeProtocolTest {
    private static final Unsafe MEMORY;
    private static final Descriptors.FileDescriptor NATIVE;
    private static final long INITIAL = 5 * 1440L + 23 * 60;

    static {
        try (var input = TimeProtocolTest.class.getResourceAsStream("/protocol48/time-4.8.pb")) {
            NATIVE =
                    Descriptors.FileDescriptor.buildFrom(
                            DescriptorProtos.FileDescriptorProto.parseFrom(input),
                            new Descriptors.FileDescriptor[0]);
            var f = Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            MEMORY = (Unsafe) f.get(null);
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    public static class TestPlayer extends Player {
        int uid;
        World owner;
        Scene scene;
        QuestManager quests;
        Account account;
        List<BasePacket> packets;
        List<String> messages;
        long saved;
        int saves;

        @Override
        public int getUid() {
            return uid;
        }

        @Override
        public World getWorld() {
            return owner;
        }

        @Override
        public Scene getScene() {
            return scene;
        }

        @Override
        public QuestManager getQuestManager() {
            return quests;
        }

        @Override
        public Account getAccount() {
            return account;
        }

        @Override
        public void sendPacket(BasePacket packet) {
            packets.add(packet);
        }

        @Override
        public void dropMessage(Object message) {
            messages.add(message.toString());
        }

        @Override
        public void save() {
            saved = getPlayerGameTime();
            saves++;
        }

        @Override
        public void onUnpause() {}
    }

    public static class TestScene extends Scene {
        TestScene() {
            super(null, null);
        }

        @Override
        public int getId() {
            return 3;
        }

        @Override
        public int getSceneTime() {
            return 1234;
        }

        @Override
        public boolean isPaused() {
            return true;
        }
    }

    public static class TestSession extends GameSession {
        TestPlayer player;

        TestSession() {
            super(null);
        }

        @Override
        public Player getPlayer() {
            return player;
        }

        @Override
        public SessionState getState() {
            return SessionState.ACTIVE;
        }
    }

    private World world;
    private TestPlayer host;
    private TestPlayer guest;
    private TestSession session;
    private static GameServerPacketHandler router;

    @BeforeAll
    static void registerHandlers() {
        assertNotNull(Grasscutter.getConfig());
        router = new GameServerPacketHandler(PacketHandler.class);
    }

    private static void set(Object instance, Class<?> owner, String name, Object value)
            throws Exception {
        var f = owner.getDeclaredField(name);
        f.setAccessible(true);
        f.set(instance, value);
    }

    private TestPlayer player(int uid) throws Exception {
        var player = (TestPlayer) MEMORY.allocateInstance(TestPlayer.class);
        player.uid = uid;
        player.owner = world;
        player.scene = (TestScene) MEMORY.allocateInstance(TestScene.class);
        player.quests = new QuestManager(player);
        player.account = new Account();
        player.account.setLocale(Locale.SIMPLIFIED_CHINESE);
        player.packets = new ArrayList<>();
        player.messages = new ArrayList<>();
        player.saved = INITIAL * 1000;
        set(player, Player.class, "playerGameTime", INITIAL * 1000);
        return player;
    }

    @BeforeEach
    void setup() throws Exception {
        world = (World) MEMORY.allocateInstance(World.class);
        host = player(10001);
        guest = player(10002);
        set(world, World.class, "host", host);
        set(world, World.class, "players", List.of(host, guest));
        set(world, World.class, "scenes", new Int2ObjectOpenHashMap<Scene>());
        set(world, World.class, "isPaused", true);
        set(world, World.class, "currentWorldTime", INITIAL * 1000);
        session = (TestSession) MEMORY.allocateInstance(TestSession.class);
        session.player = host;
    }

    private static Object field(Message message, int tag) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(tag));
    }

    private static DynamicMessage wire(BasePacket packet, int cmd, String raw) throws Exception {
        var converted = Protocol48.outbound(packet);
        assertNotNull(converted);
        assertEquals(cmd, converted.getOpcode());
        var message = DynamicMessage.parseFrom(NATIVE.findMessageTypeByName(raw), converted.getData());
        assertTrue(message.getUnknownFields().asMap().isEmpty());
        return message;
    }

    private void request(long minute, int clientMinute) {
        assertEquals(24812, Protocol48.opcode("SkipPlayerGameTimeReq"));
        var type = NATIVE.findMessageTypeByName("CNHAMEKKPFD");
        var message =
                DynamicMessage.newBuilder(type)
                        .setField(type.findFieldByNumber(7), (int) minute)
                        .setField(type.findFieldByNumber(3), clientMinute)
                        .setField(type.findFieldByNumber(12), true)
                        .build();
        router.handle(session, 24812, new byte[0], message.toByteArray());
    }

    private static BasePacket onlyPacket(TestPlayer player, int opcode) {
        var packets = player.packets.stream().filter(p -> p.getOpcode() == opcode).toList();
        assertEquals(1, packets.size(), "packet " + opcode);
        return packets.get(0);
    }

    // Original 4.8 request bodies, without headers. Do not encode these using the runtime bridge.
    @ParameterizedTest
    @CsvSource({
        "189c5d389461,11932,12436", "18a25d38d66b,11938,13782", "18ad5d38b160,11949,12337",
        "18b45d38ed60,11956,12397", "18ba5d38f36c,11962,13939", "18eb6f38a976,14315,15145",
        "18f26f38b276,14322,15154"
    })
    void capturedClockConfirmation(String body, int before, int target) throws Exception {
        set(world, World.class, "currentWorldTime", before * 1000L);
        router.handle(session, 24812, new byte[0], HexFormat.of().parseHex(body));
        assertEquals(target, world.getTotalGameTimeMinutes());
        assertEquals(target * 1000L, host.saved);
        var reply = wire(onlyPacket(host, PacketOpcodes.SkipPlayerGameTimeRsp), 21111, "EGHCALAEINJ");
        assertEquals(0, field(reply, 1));
        assertEquals(target, field(reply, 11));
        assertEquals(before, field(reply, 14));
        var clock = wire(onlyPacket(host, PacketOpcodes.PlayerGameTimeNotify), 7326, "LHJFIJDOCEB");
        assertEquals(target, field(clock, 7));
    }

    @Test
    void unrelatedCommandDoesNotMoveTheClock() {
        router.handle(session, 28321, new byte[0], HexFormat.of().parseHex("30013802"));
        assertEquals(INITIAL, world.getTotalGameTimeMinutes());
        assertEquals(0, host.saves);
        assertTrue(host.packets.isEmpty());
    }

    @Test
    void matchingPersistedMinuteStillChangesTheRunningClock() throws Exception {
        set(world, World.class, "currentWorldTime", (INITIAL - 20) * 1000);
        request(INITIAL, (int) INITIAL - 20);
        assertEquals(INITIAL, world.getTotalGameTimeMinutes());
        assertEquals(0, host.saves);
        onlyPacket(host, PacketOpcodes.SkipPlayerGameTimeRsp);
    }

    @Test
    void explicitRequestRestartsTheClockEvenWhenTheStoredValueIsIdentical() throws Exception {
        set(world, World.class, "isPaused", false);
        set(world, World.class, "lastUpdateTime", System.currentTimeMillis() - 120000);
        request(INITIAL, (int) INITIAL);
        assertTrue(world.getWorldTime() - INITIAL * 1000 < 10000);
        assertEquals(0, host.saves);
    }

    @Test
    void resumingAndPeriodicSyncKeepTheNewDay() throws Exception {
        request(9015, 8580);
        host.packets.clear();
        host.scene = null;
        set(world, World.class, "lastUpdateTime", System.currentTimeMillis() - 120000);
        world.setPaused(false);
        assertFalse(world.isPaused());
        host.packets.clear();
        set(world, World.class, "tickCount", 60);
        set(world, World.class, "lastUpdateTime", System.currentTimeMillis() - 3000);
        assertFalse(world.onTick());
        var clock = wire(onlyPacket(host, PacketOpcodes.PlayerGameTimeNotify), 7326, "LHJFIJDOCEB");
        int minute = (int) field(clock, 7);
        assertTrue(minute >= 9018 && minute < 9028);
        assertEquals(minute, host.saved / 1000);
        assertEquals(0, guest.saves);
    }

    @Test
    void commandReportsClockOverflowWithoutClaimingSuccess() throws Exception {
        set(world, World.class, "currentWorldTime", 0xffff_ffffL * 1000);
        new TimeCommand().execute(host, host, List.of("add", "1"));
        assertEquals(0xffff_ffffL, world.getTotalGameTimeMinutes());
        assertEquals(0, host.saves);
        assertTrue(host.messages.get(0).contains("时间格式无效"));
    }

    @Test
    void sceneTransitionDoesNotInterruptClockConfirmation() throws Exception {
        host.scene = null;
        request(9015, 8580);
        onlyPacket(host, PacketOpcodes.SkipPlayerGameTimeRsp);
        onlyPacket(host, PacketOpcodes.PlayerGameTimeNotify);
        assertFalse(
                host.packets.stream().anyMatch(p -> p.getOpcode() == PacketOpcodes.SceneTimeNotify));
        onlyPacket(guest, PacketOpcodes.SceneTimeNotify);
        assertEquals(9015000, host.saved);
    }

    @ParameterizedTest
    @CsvSource({
        "300178c007,960,0",
        "3001789c04,540,0",
        "3001789405,660,0",
        "300178e003,480,0",
        "300178d005,720,0",
        "100230017800,0,2"
    })
    void sceneClockUsesTimeOfDayAndExtraDays(String body, int minute, int days) throws Exception {
        router.handle(session, 24022, new byte[0], HexFormat.of().parseHex(body));
        long expected = (6L + days) * 1440 + minute;
        assertEquals(expected, world.getTotalGameTimeMinutes());
        assertEquals(expected * 1000, host.saved);
        var reply = wire(onlyPacket(host, PacketOpcodes.ChangeGameTimeRsp), 20504, "HOMOGAGEGOD");
        assertEquals(0, field(reply, 13));
        assertEquals(minute, field(reply, 9));
        assertEquals(days, field(reply, 12));
    }

    @ParameterizedTest
    @ValueSource(strings = {"78a00b", "10ffffffff0f7801", "10c08db7017801"})
    void invalidSceneClockCannotWrapTheDayCounter(String body) throws Exception {
        router.handle(session, 24022, new byte[0], HexFormat.of().parseHex(body));
        assertEquals(INITIAL, world.getTotalGameTimeMinutes());
        assertEquals(0, host.saves);
        var reply = wire(onlyPacket(host, PacketOpcodes.ChangeGameTimeRsp), 20504, "HOMOGAGEGOD");
        assertNotEquals(0, field(reply, 13));
    }

    @ParameterizedTest
    @ValueSource(strings = {"locked", "guest", "detached"})
    void refusedRequestsReplyWithoutChangingEitherClock(String reason) throws Exception {
        if (reason.equals("locked")) set(world, World.class, "timeLocked", true);
        if (reason.equals("guest")) session.player = guest;
        if (reason.equals("detached")) host.owner = null;
        request(9015, 8580);
        router.handle(session, 24022, new byte[0], HexFormat.of().parseHex("300178c007"));
        var skip =
                wire(onlyPacket(session.player, PacketOpcodes.SkipPlayerGameTimeRsp), 21111, "EGHCALAEINJ");
        var change =
                wire(onlyPacket(session.player, PacketOpcodes.ChangeGameTimeRsp), 20504, "HOMOGAGEGOD");
        int expected =
                switch (reason) {
                    case "locked" -> 129;
                    case "guest" -> 1201;
                    default -> 567;
                };
        assertEquals(expected, field(skip, 1));
        assertEquals(expected, field(change, 13));
        assertEquals(INITIAL, world.getTotalGameTimeMinutes());
        assertEquals(0, host.saves);
        assertEquals(0, guest.saves);
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 375, 754, 1439, 2895, 2147483680L})
    void nativeClockRequestPersistsAndSynchronizesTheRequestedMinute(long minute) throws Exception {
        request(minute, 8580);
        assertEquals(minute * 1000, host.saved);
        assertEquals(minute, world.getTotalGameTimeMinutes());
        assertEquals(1, host.saves);
        assertEquals(0, guest.saves);
        for (var player : List.of(host, guest)) {
            var notify =
                    player.packets.stream()
                            .filter(p -> p.getOpcode() == PacketOpcodes.PlayerGameTimeNotify)
                            .findFirst()
                            .orElseThrow();
            var clock = wire(notify, 7326, "LHJFIJDOCEB");
            assertEquals((int) minute, field(clock, 7));
            assertEquals(player.uid, field(clock, 8));
            assertTrue(
                    player.packets.stream().anyMatch(p -> p.getOpcode() == PacketOpcodes.SceneTimeNotify));
        }
        var packet =
                host.packets.stream()
                        .filter(p -> p.getOpcode() == PacketOpcodes.SkipPlayerGameTimeRsp)
                        .findFirst()
                        .orElseThrow();
        var reply = wire(packet, 21111, "EGHCALAEINJ");
        assertEquals((int) minute, field(reply, 11));
        assertEquals(8580, field(reply, 14));
        assertEquals(0, field(reply, 1));
    }

    @Test
    void nativeReplyContainsTheNewTimeRatherThanDefaultMidnight() throws Exception {
        var request =
                SkipPlayerGameTimeReq.newBuilder().setGameTime(754).setClientGameTime(900).build();
        var reply = wire(new PacketSkipPlayerGameTimeRsp(request), 21111, "EGHCALAEINJ");
        assertEquals(754, field(reply, 11));
        assertEquals(900, field(reply, 14));
    }

    @Test
    void assigningANewClockDoesNotReapplyThePreviousElapsedInterval() throws Exception {
        set(world, World.class, "isPaused", false);
        set(world, World.class, "lastUpdateTime", System.currentTimeMillis() - 120000);
        request(754, 8580);
        long elapsed = world.getWorldTime() - 754000;
        assertTrue(
                elapsed >= 0 && elapsed < 10000,
                "A 120-second old update interval must not advance the new clock");
    }

    @ParameterizedTest
    @CsvSource({
        "set 12:34,9394",
        "06:15,9015",
        "set 0,8640",
        "set 1439,8639",
        "add 90,8670",
        "add 1500,10080",
        "add 0,8580"
    })
    void timeCommandChangesAndImmediatelySynchronizesTheWorld(String text, long expected) {
        new TimeCommand().execute(host, host, List.of(text.split(" ")));
        assertEquals(expected, world.getTotalGameTimeMinutes());
        assertEquals(expected * 1000, host.saved);
        assertTrue(
                host.packets.stream().anyMatch(p -> p.getOpcode() == PacketOpcodes.PlayerGameTimeNotify));
        assertTrue(
                guest.packets.stream().anyMatch(p -> p.getOpcode() == PacketOpcodes.PlayerGameTimeNotify));
        assertFalse(host.messages.get(0).contains("commands.time."));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "24:00",
                "12:60",
                "-1",
                "1440",
                "abc",
                "set",
                "add -1",
                "add 2147483648",
                "set 12:00 extra"
            })
    void malformedTimeDoesNotChangeOrSaveTheClock(String text) {
        new TimeCommand().execute(host, host, List.of(text.split(" ")));
        assertEquals(INITIAL, world.getTotalGameTimeMinutes());
        assertEquals(0, host.saves);
        assertTrue(host.packets.isEmpty());
        assertTrue(host.messages.get(0).contains("时间格式无效"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "get"})
    void queryingTimeDoesNotMutateTheWorld(String text) {
        new TimeCommand().execute(host, host, text.isEmpty() ? List.of() : List.of(text));
        assertEquals(0, host.saves);
        assertTrue(host.messages.get(0).contains("23:00"));
    }

    @Test
    void lockedTimeReportsFailureWithoutClaimingSuccess() throws Exception {
        set(world, World.class, "timeLocked", true);
        new TimeCommand().execute(host, host, List.of("set", "12:00"));
        assertEquals(INITIAL, world.getTotalGameTimeMinutes());
        assertEquals(0, host.saves);
        assertTrue(host.messages.get(0).contains("锁定"));
    }

    @Test
    void timeCommandWorksForAConsoleTarget() {
        new TimeCommand().execute(null, host, List.of("set", "18:45"));
        assertEquals(1125, world.getGameTime());
        assertEquals(1, host.saves);
    }

    @Test
    void timeCommandIsDiscoveredByTheCommandScanner() {
        assertInstanceOf(TimeCommand.class, new CommandMap(true).getHandler("time"));
    }
}
