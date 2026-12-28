package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.tower.TowerManager;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.send.PacketTowerEnterLevelRsp;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Native button traffic through the production router; dungeon I/O is recorded at its boundary. */
class TowerEntryV100Test {
    static final String SCHEMA = "tower-entry-v100-4.8.pb";

    static class EntryPlayer extends Player {
        RecordingTower manager;

        @Override
        public TowerManager getTowerManager() {
            return manager;
        }
    }

    static class RecordingTower extends TowerManager {
        int floor;
        List<List<Long>> teams;
        List<Integer> entered;
        List<String> calls;

        RecordingTower(Player player) {
            super(player);
            entered = new ArrayList<>();
            calls = new ArrayList<>();
        }

        @Override
        public void teamSelect(int floor, List<List<Long>> teams) {
            this.floor = floor;
            this.teams = teams;
            calls.add("team");
        }

        @Override
        public int getCurrentFloorId() {
            return floor;
        }

        @Override
        public int getCurrentLevel() {
            return 1;
        }

        @Override
        public void enterLevel(int point) {
            entered.add(point);
            calls.add("enter");
        }
    }

    GameServerPacketHandler router;
    GameSession session;
    EntryPlayer player;

    @BeforeEach
    void setup() throws Exception {
        router = new GameServerPacketHandler(PacketHandler.class);
        player = allocate(EntryPlayer.class);
        player.manager = new RecordingTower(player);
        session =
                new GameSession(allocate(GameServer.class)) {
                    @Override
                    public void send(BasePacket packet) {}
                };
        session.setPlayer(player);
        session.setState(GameSession.SessionState.ACTIVE);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 45, 1234, Integer.MAX_VALUE})
    void actualNativeEntryOpcodeReachesTheTowerWithItsEntryPoint(int point) throws Exception {
        var nativeRequest = message(SCHEMA, "GDDDOHIMJKI", 15, point).build().toByteArray();
        router.handle(session, 22322, new byte[0], nativeRequest);
        assertEquals(List.of(point), player.manager.entered);
    }

    @Test
    void independentlyWrittenButtonSequenceKeepsTeamsAndThenEnters() throws Exception {
        // Native tag2=team, tag10=floor; nested tag12=packed GUIDs, tag14=team index.
        // GUIDs deliberately exceed uint32 to catch narrowing in the bridge.
        byte[] teamRequest =
                HexFormat.of().parseHex("1209620581808080107001120962058280808010700250e907");
        var nativeRequest = parse(SCHEMA, "EOOCHIPIANH", teamRequest);
        assertTrue(nativeRequest.getUnknownFields().asMap().isEmpty());
        router.handle(session, 21207, new byte[0], teamRequest);
        // Native enter-point tag15=0x78; point45. No dependency on the legacy tag13.
        router.handle(session, 22322, new byte[0], HexFormat.of().parseHex("782d"));
        assertEquals(List.of("team", "enter"), player.manager.calls);
        assertEquals(1001, player.manager.floor);
        assertEquals(List.of(List.of(4294967297L), List.of(4294967298L)), player.manager.teams);
        assertEquals(List.of(45), player.manager.entered);
    }

    @Test
    void onlyTheNativeEntryPointFieldIsUsed() {
        router.handle(session, 22322, new byte[0], HexFormat.of().parseHex("6821782d"));
        assertEquals(List.of(45), player.manager.entered);
    }

    @Test
    void inactiveSessionsCannotStartTheDungeon() {
        session.setState(GameSession.SessionState.WAITING_FOR_LOGIN);
        router.handle(session, 22322, new byte[0], HexFormat.of().parseHex("782d"));
        assertTrue(player.manager.entered.isEmpty());
    }

    @Test
    void existingEntryReplyUsesTheNativeClientSchema() throws Exception {
        var wire = Protocol48.outbound(new PacketTowerEnterLevelRsp(1001, 1));
        assertNotNull(wire);
        assertEquals(5078, wire.getOpcode());
        var nativeReply = parse(SCHEMA, "PKHDMGKOOJD", wire.getData());
        assertTrue(nativeReply.getUnknownFields().asMap().isEmpty());
        assertEquals(0, field(nativeReply, 1));
        assertEquals(1001, field(nativeReply, 8));
        assertEquals(1, field(nativeReply, 6));
        assertEquals(List.of(4, 28, 18), field(nativeReply, 13));
    }
}
