package io.grasscutter.protocol48;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;
import static emu.grasscutter.game.quest.enums.QuestState.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.data.excels.quest.QuestData;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.quest.*;
import emu.grasscutter.game.quest.enums.QuestExec;
import emu.grasscutter.game.quest.enums.QuestState;
import emu.grasscutter.game.quest.exec.ExecModifyAranaraCollectionState;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;

class AranyakaV105Test {
    private static final Gson GSON = new Gson();
    private static Descriptors.FileDescriptor schema;
    private static final int BOOK = 220055;
    private static final List<Integer> SONGS =
            List.of(12001, 12004, 12005, 12006, 12007, 12008, 12012);
    private boolean questing;
    private ItemData original;
    private TestPlayer player;

    private static class TestPlayer extends Player {
        final List<BasePacket> sent = new ArrayList<>();

        @Override
        public void sendPacket(BasePacket packet) {
            sent.add(packet);
        }

        @Override
        public void save() {}
    }

    @BeforeAll
    static void loadSchema() throws Exception {
        var bytes = Files.readAllBytes(Path.of("protocol/4.8/4.8.descriptor.pb"));
        schema =
                Descriptors.FileDescriptor.buildFrom(
                        DescriptorProtos.FileDescriptorSet.parseFrom(bytes).getFile(0),
                        new Descriptors.FileDescriptor[0]);
    }

    @BeforeEach
    void setup() {
        assertNotNull(Grasscutter.getConfig());
        questing = GAME_OPTIONS.questing.enabled;
        GAME_OPTIONS.questing.enabled = false;
        var item =
                GSON.fromJson(
                        GSON.toJsonTree(
                                Map.of(
                                        "id",
                                        BOOK,
                                        "itemType",
                                        "ITEM_MATERIAL",
                                        "materialType",
                                        "MATERIAL_ARANARA",
                                        "stackLimit",
                                        1)),
                        ItemData.class);
        original = GameData.getItemDataMap().put(BOOK, item);
        player = new TestPlayer();
    }

    @AfterEach
    void restore() {
        GAME_OPTIONS.questing.enabled = questing;
        if (original == null) GameData.getItemDataMap().remove(BOOK);
        else GameData.getItemDataMap().put(BOOK, original);
    }

    private GameItem book() {
        return new GameItem(BOOK) {
            @Override
            public void save() {}
        };
    }

    private static QuestData.QuestExecParam photo(String type, String id, String state) {
        var result = new QuestData.QuestExecParam();
        result.setType(QuestExec.QUEST_EXEC_MODIFY_ARANARA_COLLECTION_STATE);
        result.setParam(new String[] {type, id, state});
        return result;
    }

    private GameQuest progress(int id, QuestState state, QuestData.QuestExecParam... actions) {
        var parent =
                player
                        .getQuestManager()
                        .getMainQuests()
                        .computeIfAbsent(
                                id / 100,
                                (int key) ->
                                        new GameMainQuest() {
                                            final Map<Integer, GameQuest> children = new HashMap<>();

                                            @Override
                                            public Map<Integer, GameQuest> getChildQuests() {
                                                return children;
                                            }

                                            @Override
                                            public Player getOwner() {
                                                return player;
                                            }
                                        });
        var data =
                GSON.fromJson(
                        GSON.toJsonTree(
                                Map.of(
                                        "subId",
                                        id,
                                        "mainId",
                                        id / 100,
                                        "finishCond",
                                        List.of(),
                                        "failCond",
                                        List.of(),
                                        "beginExec",
                                        List.of(),
                                        "finishExec",
                                        actions)),
                        QuestData.class);
        var quest = new GameQuest(parent, data);
        quest.setState(state);
        parent.getChildQuests().put(id, quest);
        return quest;
    }

    private static Object field(Message m, int tag) {
        assertTrue(m.getUnknownFields().asMap().isEmpty());
        return m.getField(m.getDescriptorForType().findFieldByNumber(tag));
    }

    @SuppressWarnings("unchecked")
    private static List<Message> rows(BasePacket packet, int opcode, String name, int tag)
            throws Exception {
        var wire = Protocol48.outbound(packet);
        assertNotNull(wire);
        assertEquals(opcode, wire.getOpcode());
        var msg = DynamicMessage.parseFrom(schema.findMessageTypeByName(name), wire.getData());
        return (List<Message>) field(msg, tag);
    }

    private static Map<Integer, Integer> story(BasePacket packet, boolean login) throws Exception {
        var quests =
                login ? rows(packet, 9266, "EGBDJGCKJFE", 11) : rows(packet, 22545, "AEKCIJLFILB", 4);
        var result = new HashMap<Integer, Integer>();
        for (var q : quests) {
            int id = (int) field(q, 1);
            assertEquals(id / 100, field(q, 6));
            assertNull(result.put(id, (int) field(q, 2)), "duplicate subquest " + id);
        }
        return result;
    }

    private static List<Integer> songs(BasePacket packet, boolean login) throws Exception {
        var tips =
                login ? rows(packet, 27473, "LCDNBJJHBPK", 1) : rows(packet, 23184, "KBAHKAIBJMM", 13);
        return tips.stream()
                .map(
                        tip -> {
                            assertEquals(3, field(tip, 2));
                            return (int) field(tip, 4);
                        })
                .toList();
    }

    private static Map<Integer, Integer> album(BasePacket packet) throws Exception {
        var suites = rows(packet, 225, "EDNBOCPKAFN", 7);
        assertEquals(1, suites.size());
        var suite = suites.get(0);
        assertEquals(1, field(suite, 4));
        var result = new HashMap<Integer, Integer>();
        for (Object row : (List<?>) field(suite, 11)) {
            var entry = (Message) row;
            var state = (Descriptors.EnumValueDescriptor) field(entry, 2);
            assertNull(result.put((int) field(entry, 1), state.getNumber()));
        }
        return result;
    }

    @Test
    void noBookNoSyntheticProgress() throws Exception {
        Aranyaka48.onLogin(player);
        Aranyaka48.onObtained(player);
        assertTrue(player.sent.isEmpty());
        assertTrue(story(new PacketQuestListNotify(player), true).isEmpty());
    }

    @Test
    void singleGrantSendsAllTabsAfterInventoryWithoutSavingQuestProgress() throws Exception {
        assertTrue(player.getInventory().addItem(book()));
        assertEquals(4, player.sent.size());
        assertInstanceOf(PacketStoreItemChangeNotify.class, player.sent.get(0));
        var story = story(player.sent.get(1), false);
        assertEquals(70, story.size());
        for (int id : List.of(7302515, 7303803, 7301417, 7306106, 7300001, 7309905)) {
            assertEquals(3, story.get(id));
        }
        assertEquals(SONGS, songs(player.sent.get(2), false));
        var photos = album(player.sent.get(3));
        assertEquals(15, photos.size());
        for (int id = 1; id <= 15; id++) assertEquals(2, photos.get(id));
        assertTrue(player.getQuestManager().getMainQuests().isEmpty());
        assertEquals(1, player.getInventory().getItemCountById(BOOK));
    }

    @Test
    void catalogGrantAndReloginAgree() throws Exception {
        player.getInventory().addCatalogItems(List.of(book()));
        assertEquals(4, player.sent.size());
        var grant = List.copyOf(player.sent);
        player.sent.clear();
        var login = new PacketQuestListNotify(player);
        Aranyaka48.onLogin(player);
        assertEquals(2, player.sent.size());
        assertEquals(story(grant.get(1), false), story(login, true));
        assertEquals(SONGS, songs(player.sent.get(0), true));
        assertEquals(album(grant.get(3)), album(player.sent.get(1)));
    }

    @Test
    void activeAndCompletedRowsStayUniqueAndUnstartedRowsStayUnchangedInStorage() throws Exception {
        var active = progress(7302515, QUEST_STATE_UNFINISHED);
        progress(7303803, QUEST_STATE_FINISHED);
        var later = progress(7309905, QUEST_STATE_UNSTARTED);
        player.getInventory().addItems(List.of(book()));
        var delta = story(player.sent.get(1), false);
        assertEquals(68, delta.size());
        assertFalse(delta.containsKey(7302515));
        var login = story(new PacketQuestListNotify(player), true);
        assertEquals(70, login.size());
        assertEquals(2, login.get(7302515));
        assertEquals(3, login.get(7303803));
        assertEquals(3, login.get(7309905));
        assertEquals(QUEST_STATE_UNFINISHED, active.getState());
        assertEquals(QUEST_STATE_UNSTARTED, later.getState());
    }

    @Test
    void questingUsesActualUnlocksAndLiveChangesOnly() throws Exception {
        GAME_OPTIONS.questing.enabled = true;
        player.getInventory().addItem(book());
        assertEquals(1, player.sent.size());
        assertTrue(story(new PacketQuestListNotify(player), true).isEmpty());
        player.sent.clear();
        var song = progress(7300309, QUEST_STATE_FINISHED);
        Aranyaka48.onQuestFinished(song);
        assertEquals(List.of(12001), songs(player.sent.get(0), false));
        var quest = progress(7309804, QUEST_STATE_FINISHED, photo("1", "1", "2"));
        var action = quest.getQuestData().getFinishExec().get(0);
        assertTrue(new ExecModifyAranaraCollectionState().execute(quest, action, action.getParam()));
        assertEquals(Map.of(1, 2), album(player.sent.get(1)));
        player.sent.clear();
        Aranyaka48.onLogin(player);
        assertEquals(List.of(12001), songs(player.sent.get(0), true));
        assertEquals(Map.of(1, 2), album(player.sent.get(1)));
    }

    @Test
    void realAlbumCompletionWinsAndBadOptionalRowsAreIgnored() throws Exception {
        progress(
                7332501,
                QUEST_STATE_FINISHED,
                photo("1", "15", "3"),
                photo("1", "15", "1"),
                photo("1", "bad", "3"),
                photo("1", "16", "3"),
                photo("2", "1", "3"));
        player.getInventory().addItem(book());
        var photos = album(player.sent.get(3));
        assertEquals(15, photos.size());
        assertEquals(3, photos.get(15));
        assertEquals(2, photos.get(1));
    }
}
