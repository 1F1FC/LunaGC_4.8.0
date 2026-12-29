package io.grasscutter.protocol48;

import static emu.grasscutter.config.Configuration.GAME_INFO;
import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.ByteString;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.command.CommandMap;
import emu.grasscutter.command.commands.GameSpeedCommand;
import emu.grasscutter.game.Account;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.world.World;
import emu.grasscutter.net.proto.PlayerSetPauseReqOuterClass.PlayerSetPauseReq;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.HandlerPlayerSetPauseReq;
import emu.grasscutter.server.packet.send.GameSpeedScript;
import emu.grasscutter.utils.lang.Language;
import java.net.InetSocketAddress;
import java.nio.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GameSpeedV103Test {
    private static final int SPEED = 20670;

    static class MemoryPlayer extends Player {
        String feedback;

        @Override
        public void dropMessage(Object message) {
            feedback = message.toString();
        }
    }

    static class MemoryWorld extends World {
        MemoryWorld() {
            super(null);
        }

        boolean paused;

        @Override
        public void setPaused(boolean value) {
            paused = value;
        }

        @Override
        public boolean isPaused() {
            return paused;
        }
    }

    private final List<byte[]> frames = new ArrayList<>();
    private boolean failWrite;
    private boolean encrypted;
    private MemoryPlayer player;
    private GameSession session;
    private final GameSpeedCommand command = new GameSpeedCommand();

    @BeforeAll
    static void init() {
        assertNotNull(Grasscutter.getConfig());
    }

    @BeforeEach
    void setup() throws Exception {
        encrypted = GAME_INFO.useXorEncryption;
        GAME_INFO.useXorEncryption = false;
        player = allocate(MemoryPlayer.class);
        set(player, Player.class, "world", allocate(MemoryWorld.class));
        session = new GameSession(null);
        session.setState(GameSession.SessionState.ACTIVE);
        session.setAccount(new Account());
        session.setPlayer(player);
        session.onConnected(
                new GameSessionManager.KcpTunnel() {
                    public InetSocketAddress getAddress() {
                        return new InetSocketAddress("127.0.0.1", 22101);
                    }

                    public void writeData(byte[] bytes) {
                        if (failWrite) throw new IllegalStateException("simulated closed transport");
                        frames.add(bytes.clone());
                    }

                    public void close() {}

                    public int getSrtt() {
                        return 1;
                    }
                });
    }

    @AfterEach
    void restore() {
        GAME_INFO.useXorEncryption = encrypted;
    }

    private void execute(String arg) {
        command.execute(player, player, List.of(arg));
    }

    private void assertSpeed(byte[] frame, double multiplier) throws Exception {
        var buf = ByteBuffer.wrap(frame);
        assertEquals(0x4567, Short.toUnsignedInt(buf.getShort()));
        assertEquals(SPEED, Short.toUnsignedInt(buf.getShort()));
        int header = Short.toUnsignedInt(buf.getShort());
        byte[] body = new byte[buf.getInt()];
        buf.position(buf.position() + header);
        buf.get(body);
        assertEquals(0x89ab, Short.toUnsignedInt(buf.getShort()));
        assertFalse(buf.hasRemaining());
        var decoded = parse("game-speed-v103-4.8.pb", "FNHIOIPJHCH", body);
        assertTrue(decoded.getUnknownFields().asMap().isEmpty());
        assertEquals(0, field(decoded, 11));
        byte[] code = ((ByteString) field(decoded, 8)).toByteArray();
        assertEquals(multiplier, ByteBuffer.wrap(code).order(ByteOrder.LITTLE_ENDIAN).getDouble(126));
        assertArrayEquals(GameSpeedScript.forMultiplier(multiplier), code);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2", "1", "0.02x", "12.345", "100X", "1.25×", "1e-3"})
    void speedAliasWritesOneCorrectFrameThroughRealSession(String arg) throws Exception {
        var commands = new CommandMap().registerCommand(command.getLabel(), command);
        assertSame(command, commands.getHandler("speed"));
        commands.getHandler("speed").execute(player, player, List.of(arg));
        assertEquals(1, frames.size());
        assertSpeed(frames.get(0), GameSpeedScript.parseMultiplier(arg));
    }

    @Test
    void noSuccessFeedbackOnFailedTransport() {
        failWrite = true;
        execute("2");
        assertTrue(frames.isEmpty());
        assertEquals(Language.translate(player, "commands.gamespeed.failed"), player.feedback);
    }

    private void pause(boolean paused) throws Exception {
        var req = PlayerSetPauseReq.newBuilder().setIsPaused(paused).build();
        new HandlerPlayerSetPauseReq().handle(session, new byte[0], req.toByteArray());
    }

    @Test
    void resumeRestoresOnlyTheLatestMultiplierAndResetStopsIt() throws Exception {
        execute("2");
        execute("0.5");
        pause(true);
        pause(false);
        execute("1");
        pause(true);
        pause(false);
        var speeds = frames.stream().filter(f -> ByteBuffer.wrap(f).getShort(2) == SPEED).toList();
        assertEquals(4, speeds.size());
        assertSpeed(speeds.get(0), 2);
        assertSpeed(speeds.get(1), 0.5);
        assertSpeed(speeds.get(2), 0.5);
        assertSpeed(speeds.get(3), 1);
    }

    @Test
    void listBadValuesAndExtraArgumentsSendNothing() {
        for (String input : List.of("0", "-1", "NaN", "Infinity", "1e100", "1e-1000", "bad", "list"))
            execute(input);
        command.execute(player, player, List.of());
        command.execute(player, player, List.of("1", "2"));
        assertTrue(frames.isEmpty());
    }
}
