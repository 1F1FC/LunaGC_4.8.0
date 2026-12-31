package io.grasscutter.protocol48;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.protobuf.*;
import com.google.protobuf.DescriptorProtos.FileDescriptorSet;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.avatar.*;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.net.packet.PacketHandler;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.GameServerPacketHandler;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The map request and the post-teleport interaction are two different 4.8 exchanges. */
class RechargeSelectionV132Test {
    private static final String SKILL = "0a0d08e0ade2047003da720348814b";
    private static final String TRAVELER = "0a0d0885ade2047003da720348f803";
    private static final String AYAKA = "0a0d0882ade2047003da720348c901";
    // BDKKMECGOJC tags 2 and 11: activity 5202, reason 12.
    private static final String ACTIVITY = "10d228580c";
    private static final Map<Integer, AvatarData> avatars = new HashMap<>();
    private static final Map<Integer, AvatarSkillDepotData> depots = new HashMap<>();
    private static Descriptors.FileDescriptor nativeSchema;
    private static GameServerPacketHandler router;
    private final RechargeEntryProtocolTest entrance = new RechargeEntryProtocolTest();

    @BeforeAll
    static void load() throws Exception {
        RechargeEntryProtocolTest.resources();
        router = new GameServerPacketHandler(PacketHandler.class);
        try (var in =
                RechargeSelectionV132Test.class.getResourceAsStream("/protocol48/all-native-v78.pb")) {
            nativeSchema =
                    Descriptors.FileDescriptor.buildFrom(
                            FileDescriptorSet.parseFrom(in).getFile(0), new Descriptors.FileDescriptor[0]);
        }
        avatars.putAll(GameData.getAvatarDataMap());
        depots.putAll(GameData.getAvatarSkillDepotDataMap());
        var excel = Path.of("resources/ExcelBinOutput");
        var gson = new Gson();
        for (var avatar :
                gson.fromJson(
                        Files.readString(excel.resolve("AvatarExcelConfigData.json")), AvatarData[].class))
            GameData.getAvatarDataMap().put(avatar.getId(), avatar);
        for (var depot :
                gson.fromJson(
                        Files.readString(excel.resolve("AvatarSkillDepotExcelConfigData.json")),
                        AvatarSkillDepotData[].class))
            GameData.getAvatarSkillDepotDataMap().put(depot.getId(), depot);
    }

    @AfterAll
    static void restore() {
        GameData.getAvatarDataMap().clear();
        GameData.getAvatarDataMap().putAll(avatars);
        GameData.getAvatarSkillDepotDataMap().clear();
        GameData.getAvatarSkillDepotDataMap().putAll(depots);
        RechargeEntryProtocolTest.restore();
    }

    @BeforeEach
    void setup() throws Exception {
        entrance.setup();
        entrance.router = router;
    }

    @AfterEach
    void reset() {
        entrance.reset();
    }

    private static Object field(Message message, int tag) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(tag));
    }

    private void send(String hex) throws Exception {
        var bytes = HexFormat.of().parseHex(hex);
        var request =
                DynamicMessage.parseFrom(nativeSchema.findMessageTypeByName("BDKKMECGOJC"), bytes);
        assertTrue(request.getUnknownFields().asMap().isEmpty());
        entrance.player.packets.clear();
        router.handle(entrance.session, 7386, new byte[0], bytes);
    }

    private Message selection(String hex) throws Exception {
        send(hex);
        assertEquals(
                1,
                entrance.player.packets.size(),
                "4.8 interaction is waiting for the recommendation batch response");
        var reply = Protocol48.outbound(entrance.player.packets.get(0));
        assertNotNull(reply);
        assertEquals(28324, reply.getOpcode());
        var result =
                DynamicMessage.parseFrom(
                        nativeSchema.findMessageTypeByName("MMKBIIGHBDF"), reply.getData());
        assertTrue(result.getUnknownFields().asMap().isEmpty());
        assertEquals(12, field(result, 15));
        assertEquals(5202, field(result, 6));
        return result;
    }

    private static List<?> entries(Message response) {
        assertEquals(0, field(response, 3));
        var items = (List<?>) field(response, 7);
        assertFalse(items.isEmpty(), "The 4.8 receiver ignores an empty list");
        return items;
    }

    private static void skills(Object row, int avatar, int depot, Integer... expected) {
        var item = (Message) row;
        assertTrue(item.getUnknownFields().asMap().isEmpty());
        assertEquals(avatar, field(item, 3));
        assertEquals(3, field(item, 11));
        assertEquals(0, field(item, 12));
        var skill = (Message) field(item, 1287);
        assertTrue(skill.getUnknownFields().asMap().isEmpty());
        assertEquals(depot, field(skill, 7));
        assertEquals(List.of(expected), field(skill, 3));
    }

    @Test
    void portalClickAfterTeleportReturnsMatchingSkillPreviews() throws Exception {
        entrance.levels(entrance.query(false, 3, 1344), 6);
        entrance.teleport();
        assertEquals(1, entrance.world.transfers);
        var response = selection(SKILL + TRAVELER + AYAKA + ACTIVITY);
        assertEquals(false, field(response, 11));
        var items = entries(response);
        assertEquals(3, items.size());
        skills(items.get(0), 10000096, 9601, 10961, 10962, 10965);
        skills(items.get(1), 10000005, 504, 100543, 10067, 10068);
        skills(items.get(2), 10000002, 201, 10024, 10018, 10019);
        assertEquals(response, selection(SKILL + TRAVELER + AYAKA + ACTIVITY));
        assertEquals(1, entrance.world.transfers);
    }

    @Test
    void productionRouteUsesTheBatchOpcodes() {
        assertEquals(7386, Protocol48.opcode("GetGameplayRecommendationBatchReq"));
        assertEquals(28324, Protocol48.opcode("GetGameplayRecommendationBatchRsp"));
    }

    @Test
    void firstDayAndOptionalFlagSurviveTheInteraction() throws Exception {
        entrance.day(1);
        entrance.levels(entrance.query(true, 3, 1344), 1);
        var reply = selection(SKILL + ACTIVITY + "6801");
        assertEquals(true, field(reply, 11));
        skills(entries(reply).get(0), 10000096, 9601, 10961, 10962, 10965);
    }

    @Test
    void everyFormalAvatarFitsInOneBatch() throws Exception {
        var rows =
                GameData.getAvatarDataMap().values().stream()
                        .filter(a -> "AVATAR_FORMAL".equals(a.getUseType()))
                        .toList();
        assertTrue(rows.size() >= 80);
        var batch = UnknownFieldSet.newBuilder();
        for (var avatar : rows) {
            var skill =
                    UnknownFieldSet.newBuilder().mergeVarintField(9, avatar.getSkillDepotId()).build();
            var row =
                    UnknownFieldSet.newBuilder()
                            .mergeVarintField(1, avatar.getId())
                            .mergeVarintField(14, 3)
                            .mergeLengthDelimitedField(1835, skill.toByteString())
                            .build();
            batch.mergeLengthDelimitedField(1, row.toByteString());
        }
        var result =
                entries(selection(HexFormat.of().formatHex(batch.build().toByteArray()) + ACTIVITY));
        assertEquals(rows.size(), result.size());
        for (int i = 0; i < rows.size(); i++) {
            var item = (Message) result.get(i);
            var avatar = rows.get(i);
            assertEquals(avatar.getId(), field(item, 3));
            assertEquals(0, field(item, 12));
            var skill = (Message) field(item, 1287);
            assertEquals(avatar.getSkillDepotId(), field(skill, 7));
            var ids = (List<?>) field(skill, 3);
            var depot = GameData.getAvatarSkillDepotDataMap().get(avatar.getSkillDepotId());
            assertEquals(depot.getEnergySkill() > 0 ? 3 : 1, ids.size(), "depot " + depot.getId());
            assertFalse(ids.contains(0));
        }
    }

    @Test
    void omittedDepotUsesCurrentTravelerElementThenAvatarDefault() throws Exception {
        var traveler = new Avatar();
        RechargeEntryProtocolTest.set(traveler, Avatar.class, "skillDepotId", 508);
        entrance.player.getAvatars().getAvatars().put(10000005, traveler);
        var items =
                entries(selection("0a0a0885ade2047003da7200" + "0a0a08e0ade2047003da7200" + ACTIVITY));
        skills(items.get(0), 10000005, 508, 100547, 10117, 10118);
        skills(items.get(1), 10000096, 9601, 10961, 10962, 10965);
    }

    @Test
    void otherProfilesAndActivitiesDoNotOpenRechargeDisk() throws Exception {
        for (var header : List.of("", "10d2285804", "10d128580c", "580c")) {
            send(SKILL + header);
            assertTrue(entrance.player.packets.isEmpty());
        }
    }

    @Test
    void badRowsDoNotHideAValidPreview() throws Exception {
        var items =
                entries(
                        selection(
                                "0a0d0882ade2047003da720348814b"
                                        + "0a0d08e7b4e2047003da720348814b"
                                        + "0a027002"
                                        + SKILL
                                        + ACTIVITY));
        assertEquals(4, items.size());
        assertEquals(5, field((Message) items.get(0), 12));
        assertEquals(115, field((Message) items.get(1), 12));
        assertNotEquals(0, field((Message) items.get(2), 12));
        skills(items.get(3), 10000096, 9601, 10961, 10962, 10965);
    }

    @Test
    void emptyRequestDoesNotInventAvatars() throws Exception {
        var result = selection(ACTIVITY);
        assertNotEquals(0, field(result, 3));
        assertEquals(List.of(), field(result, 7));
    }

    @ParameterizedTest
    @ValueSource(strings = {"closed", "future", "questing"})
    void selectionUsesTheMapOpeningConditions(String condition) throws Exception {
        switch (condition) {
            case "closed" -> entrance.player.activities.open = false;
            case "future" -> entrance.day(0);
            case "questing" -> GAME_OPTIONS.questing.enabled = true;
        }
        var result = selection(SKILL + ACTIVITY);
        assertEquals(860, field(result, 3));
        assertEquals(List.of(), field(result, 7));
    }
}
