package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import com.google.protobuf.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.*;
import emu.grasscutter.game.avatar.AvatarStorage;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.systems.InventorySystem;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.GameServer;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.recv.HandlerSeaLampFlyLampReq;
import emu.grasscutter.server.packet.send.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class XiaoLanternV106Test {
    private static final long GUID = 123456789L;
    private static Descriptors.FileDescriptor nativeSchema;
    private static ItemData itemData;
    private static GadgetData gadgetData;
    private final WidgetPlacementV71Test env = new WidgetPlacementV71Test();
    private LanternScene scene;
    private GameItem stack;

    public static class LanternScene extends WidgetPlacementV71Test.TestScene {
        boolean failCreation;

        @Override
        public void addEntity(GameEntity entity) {
            if (failCreation) {
                entities.put(entity.getId(), entity);
                throw new IllegalStateException("Simulated failure in creation hook");
            }
            super.addEntity(entity);
        }

        @Override
        public int getSceneTimeSeconds() {
            return 100;
        }

        @Override
        public void broadcastPacket(BasePacket packet) {
            player.packets.add(packet);
        }
    }

    @BeforeAll
    static void resources() throws Exception {
        try (var in = XiaoLanternV106Test.class.getResourceAsStream("/protocol48/all-native-v78.pb")) {
            nativeSchema =
                    Descriptors.FileDescriptor.buildFrom(
                            DescriptorProtos.FileDescriptorSet.parseFrom(in).getFile(0),
                            new Descriptors.FileDescriptor[0]);
        }
        itemData = row("Material", 200004, ItemData.class);
        itemData.onLoad();
        gadgetData = row("Gadget", 70800017, GadgetData.class);
    }

    private static <T> T row(String table, int id, Class<T> type) throws Exception {
        var path = Path.of("resources/ExcelBinOutput/" + table + "ExcelConfigData.json");
        for (var row : JsonParser.parseString(Files.readString(path)).getAsJsonArray())
            if (row.getAsJsonObject().get("id").getAsInt() == id) return new Gson().fromJson(row, type);
        throw new AssertionError(id);
    }

    @BeforeEach
    void setup() throws Exception {
        env.setup();
        env.router.registerPacketHandler(HandlerSeaLampFlyLampReq.class);
        scene = allocate(LanternScene.class);
        scene.player = env.player;
        scene.entities = new HashMap<>();
        env.player.scene = scene;
        env.player.position.set(2287, 230, -813);
        env.player.inventory = new Inventory(env.player);
        var server = allocate(GameServer.class);
        set(server, GameServer.class, "inventorySystem", new InventorySystem(server));
        set(env.session, GameSession.class, "server", server);
        GameData.getItemDataMap().put(200004, itemData);
        GameData.getGadgetDataMap().put(70800017, gadgetData);
        stack = new GameItem(itemData, 2);
        set(stack, GameItem.class, "guid", GUID);
        env.player.inventory.getItems().put(GUID, stack);
        env.player.inventory.getInventoryTab(ItemType.ITEM_MATERIAL).onAddItem(stack);
    }

    @AfterEach
    void cleanup() {
        env.cleanup();
    }

    private Message decode(String type, byte[] body) throws Exception {
        var decoded = DynamicMessage.parseFrom(nativeSchema.findMessageTypeByName(type), body);
        assertTrue(decoded.getUnknownFields().asMap().isEmpty());
        return decoded;
    }

    private Message packet(Class<?> type, int opcode, String name) throws Exception {
        var packets = env.player.packets.stream().filter(type::isInstance).toList();
        assertEquals(1, packets.size(), type.getSimpleName());
        var sent = Protocol48.outbound(packets.get(0));
        assertNotNull(sent);
        assertEquals(opcode, sent.getOpcode());
        return decode(name, sent.getData());
    }

    private Message use(byte[] payload) throws Exception {
        env.player.packets.clear();
        env.router.handle(env.session, 259, new byte[0], payload);
        return packet(PacketSeaLampFlyLampRsp.class, 7205, "JOOJNKFJKBH");
    }

    // Captured 4.8 request bodies, with the transport headers omitted.
    @ParameterizedTest
    @ValueSource(
            strings = {
                "100138014a0f0dfddf0e451570fd65431d60314bc470c49a0c",
                "38014a0f0d9cf20e451570fd65431d5c394bc470c49a0c",
                "100138014a0f0d9ef90e4515d66366431d93f14ac470c49a0c",
                "100138014a0f0d77e80e45150a1766431db8fa4ac470c49a0c",
                "100238014a0f0d9cf20e451570fd65431d5c394bc470c49a0c",
                "100138014a0f0d9cf20e451570fd65431d5c394bc470c49a0c",
                "38014a0f0dc5f70e45153d4a66431d9c834bc470c49a0c",
                "38014a0f0d77e80e45150a1766431db8fa4ac470c49a0c"
            })
    void recordedRequestsConsumeOneAndPublishOneGadget(String hex) throws Exception {
        var bytes = HexFormat.of().parseHex(hex);
        var request = decode("DMDJBIECEPI", bytes);
        var rsp = use(bytes);
        assertEquals(0, field(rsp, 8));
        assertEquals(200004, field(rsp, 10));
        assertEquals(1, field(rsp, 13));
        assertEquals(1, stack.getCount());
        var changed = packet(PacketStoreItemChangeNotify.class, 6355, "FOGIHHJKLCM");
        var item = (Message) ((List<?>) field(changed, 8)).get(0);
        assertEquals(GUID, field(item, 2));
        assertEquals(1, field((Message) field(item, 5), 1));
        var notify = packet(PacketSeaLampFlyLampNotify.class, 6314, "IGOPKNLIPFE");
        assertEquals(field(request, 2), field(notify, 3));
        assertEquals(field(request, 9), field(notify, 9));
        assertEquals(200004, field(notify, 14));
        assertEquals(1, field(notify, 7));
        var appear = packet(PacketSceneEntityAppearNotify.class, 21014, "LHNIPONJCPF");
        var entity = (Message) ((List<?>) field(appear, 8)).get(0);
        var gadget = (Message) field(entity, 13);
        assertEquals(70800017, field(gadget, 1));
        assertEquals(0x01000001, field(gadget, 4));
        assertEquals(field(request, 9), field((Message) field(entity, 4), 1));
        assertEquals(1, scene.entities.size());
        var lamp = assertInstanceOf(EntityXiaoLantern.class, scene.entities.get(field(entity, 2)));
        lamp.onTick(129);
        assertEquals(1, scene.entities.size());
        lamp.onTick(130);
        assertTrue(scene.entities.isEmpty());
    }

    @Test
    void lastLanternIsDeletedAndCannotBeSpentTwice() throws Exception {
        stack.setCount(1);
        var body = HexFormat.of().parseHex("380170c49a0c");
        assertEquals(0, field(use(body), 8));
        assertNull(env.player.inventory.getItemById(200004));
        assertNull(env.player.inventory.getItemByGuid(GUID));
        assertEquals(
                List.of(GUID), field(packet(PacketStoreItemDelNotify.class, 5922, "IHNKGPJEOEI"), 3));
        assertTrue(
                scene.entities.values().iterator().next().getPosition().equal3d(env.player.position));
        assertNotEquals(0, field(use(body), 8));
        assertEquals(1, env.player.packets.size());
        assertEquals(1, scene.entities.size());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "70c49a0c",
                "380270c49a0c",
                "38ffffffff0f70c49a0c",
                "380170c59a0c",
                "38014a050d0000c07f70c49a0c",
                "38014a050d0000807f70c49a0c",
                "38014a0070c49a0c"
            })
    void badCountItemOrPositionDoesNotSpendOrSpawn(String hex) throws Exception {
        var result = use(HexFormat.of().parseHex(hex));
        assertNotEquals(0, field(result, 8));
        assertEquals(0, field(result, 13));
        assertEquals(2, stack.getCount());
        assertEquals(1, env.player.packets.size());
        assertTrue(scene.entities.isEmpty());
    }

    @Test
    void missingSceneOrGadgetDoesNotSpend() throws Exception {
        var body = HexFormat.of().parseHex("380170c49a0c");
        env.player.scene = null;
        assertNotEquals(0, field(use(body), 8));
        env.player.scene = scene;
        GameData.getGadgetDataMap().remove(70800017);
        assertNotEquals(0, field(use(body), 8));
        assertEquals(2, stack.getCount());
        assertTrue(scene.entities.isEmpty());
    }

    @Test
    void failedCreationRollsBackTheEntityBeforeDebiting() throws Exception {
        scene.failCreation = true;
        var result = use(HexFormat.of().parseHex("380170c49a0c"));
        assertNotEquals(0, field(result, 8));
        assertTrue(scene.entities.isEmpty());
        assertEquals(2, stack.getCount());
        assertEquals(1, env.player.packets.size());
    }

    @Test
    void repeatedClickWithSameCoordinatesSpendsOnlyTheRemainingStock() throws Exception {
        var bytes = HexFormat.of().parseHex("38014a0f0d77e80e45150a1766431db8fa4ac470c49a0c");
        assertEquals(0, field(use(bytes), 8));
        assertEquals(0, field(use(bytes), 8));
        assertNotEquals(0, field(use(bytes), 8));
        assertEquals(0, stack.getCount());
        assertEquals(2, scene.entities.size());
    }

    @Test
    void ordinaryUseItemConsumesExactlyOnceWithoutVehicleMetadata() throws Exception {
        set(env.player, Player.class, "avatars", new AvatarStorage(env.player));
        var items = env.session.getServer().getInventorySystem();
        assertNull(items.useItem(env.player, 0, GUID, 2, 0, false));
        assertSame(stack, items.useItem(env.player, 0, GUID, 1, 0, false));
        assertEquals(1, stack.getCount());
        assertEquals(1, scene.entities.size());
        assertInstanceOf(EntityXiaoLantern.class, scene.entities.values().iterator().next());
    }
}
