package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.protobuf.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.mail.Mail;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.*;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MailRecoveryV92Test {
    static final String SCHEMA = "mail-v92-4.8.pb";
    static final int ITEM = 987654;
    MemoryPlayer player;
    MemorySession session;
    GameServerPacketHandler router;
    ItemData previous;

    public static class MemoryPlayer extends Player {
        List<Mail> inbox;
        List<BasePacket> packets;
        MemoryInventory inventory;
        int saves;

        @Override
        public int getUid() {
            return 3333;
        }

        @Override
        public List<Mail> getAllMail() {
            return inbox;
        }

        @Override
        public Mail getMail(int id) {
            return id >= 0 && id < inbox.size() ? inbox.get(id) : null;
        }

        @Override
        public int getMailId(Mail mail) {
            return inbox.indexOf(mail);
        }

        @Override
        public boolean replaceMailByIndex(int id, Mail mail) {
            inbox.set(id, mail);
            return true;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        @Override
        public void sendPacket(BasePacket packet) {
            packets.add(packet);
        }

        @Override
        public void save() {
            saves++;
        }
    }

    public static class MemoryInventory extends Inventory {
        int granted;

        MemoryInventory(Player player) {
            super(player);
        }

        @Override
        public synchronized void addItems(Collection<GameItem> items, ActionReason reason) {
            for (var item : items) granted += item.getCount();
        }
    }

    public static class MemorySession extends GameSession {
        MemoryPlayer player;

        MemorySession() {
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

        @Override
        public void send(BasePacket packet) {
            player.sendPacket(packet);
        }
    }

    @BeforeEach
    void setup() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        player = allocate(MemoryPlayer.class);
        player.inbox = new ArrayList<>();
        player.packets = new ArrayList<>();
        player.inventory = new MemoryInventory(player);
        session = allocate(MemorySession.class);
        session.player = player;
        router = allocate(GameServerPacketHandler.class);
        set(
                router,
                GameServerPacketHandler.class,
                "handlers",
                new Int2ObjectOpenHashMap<PacketHandler>());
        for (var type :
                List.of(
                        HandlerGetAllMailReq.class,
                        HandlerGetAllMailNotify.class,
                        HandlerGetMailItemReq.class,
                        HandlerReadMailNotify.class,
                        HandlerChangeMailStarNotify.class)) router.registerPacketHandler(type);
        var data =
                new Gson()
                        .fromJson(
                                "{\"id\":"
                                        + ITEM
                                        + ",\"stackLimit\":100,\"itemType\":\"ITEM_MATERIAL\",\"materialType\":\"MATERIAL_MATERIAL\"}",
                                ItemData.class);
        data.onLoad();
        previous = GameData.getItemDataMap().put(ITEM, data);
    }

    @AfterEach
    void restore() {
        if (previous == null) GameData.getItemDataMap().remove(ITEM);
        else GameData.getItemDataMap().put(ITEM, previous);
    }

    Mail mail(int state, int seconds) {
        var mail =
                new Mail(
                        new Mail.MailContent("Mailbox title", "Mailbox body", "Server sender"),
                        List.of(new Mail.MailItem(ITEM, 5, 20)),
                        Instant.now().getEpochSecond() + seconds,
                        0,
                        state);
        player.inbox.add(mail);
        return mail;
    }

    void route(int opcode, DynamicMessage.Builder request) {
        router.handle(session, opcode, new byte[0], request.build().toByteArray());
    }

    DynamicMessage reply(Class<?> type, int opcode, String raw) throws Exception {
        var packet = player.packets.stream().filter(type::isInstance).reduce((a, b) -> b).orElseThrow();
        var wire = Protocol48.outbound(packet);
        assertNotNull(wire);
        assertEquals(opcode, wire.getOpcode());
        var result = parse(SCHEMA, raw, wire.getData());
        assertTrue(result.getUnknownFields().asMap().isEmpty());
        return result;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void openingEmptyInboxAcknowledgesAndFinishesTransfer(boolean collected) throws Exception {
        assertEquals(9859, Protocol48.opcode("GetAllMailReq"));
        route(9859, message(SCHEMA, "AOCGPNJLPNP", 4, collected ? 1 : 0));
        var ack = reply(PacketGetAllMailRsp.class, 200, "JGJOMJDIELJ");
        assertEquals(collected, field(ack, 2));
        assertEquals(0, field(ack, 6));
        var result = reply(PacketGetAllMailResultNotify.class, 21064, "AJOOOCKCDKP");
        assertEquals(collected, field(result, 2));
        assertEquals(1, field(result, 7));
        assertEquals(1, field(result, 12));
        assertFalse(((String) field(result, 4)).isEmpty());
        assertTrue(((List<?>) field(result, 3)).isEmpty());
        assertEquals(2, player.packets.size());
    }

    @Test
    void normalAndGiftRequestsFilterMailboxAndExpiredMessages() throws Exception {
        mail(1, 600);
        mail(1, -600);
        mail(3, 600);
        route(9859, message(SCHEMA, "AOCGPNJLPNP", 4, 0));
        var result = reply(PacketGetAllMailResultNotify.class, 21064, "AJOOOCKCDKP");
        var mails = (List<?>) field(result, 3);
        assertEquals(1, mails.size());
        var mail = (DynamicMessage) mails.get(0);
        var text = (DynamicMessage) field(mail, 4);
        assertEquals("Mailbox title", field(text, 1));
        assertEquals("Mailbox body", field(text, 2));
        assertEquals("Server sender", field(text, 3));
        var attachment = (DynamicMessage) ((List<?>) field(mail, 7)).get(0);
        var equip = (DynamicMessage) field(attachment, 1);
        assertEquals(5, field(equip, 2));
        assertEquals(20, field(equip, 3));
        route(9859, message(SCHEMA, "AOCGPNJLPNP", 4, 1));
        result = reply(PacketGetAllMailResultNotify.class, 21064, "AJOOOCKCDKP");
        assertEquals(1, ((List<?>) field(result, 3)).size());
        assertEquals(2, field((DynamicMessage) ((List<?>) field(result, 3)).get(0), 1));
    }

    @Test
    void loginNotificationStillCompletesWithoutRequestAcknowledgement() throws Exception {
        route(3795, message(SCHEMA, "MEFAIFIGMKL", 4, 0));
        assertEquals(1, player.packets.size());
        assertEquals(1, field(reply(PacketGetAllMailResultNotify.class, 21064, "AJOOOCKCDKP"), 12));
    }

    DynamicMessage.Builder ids(String raw, int tag, int... values) throws Exception {
        var builder = message(SCHEMA, raw);
        for (int value : values)
            builder.addRepeatedField(builder.getDescriptorForType().findFieldByNumber(tag), value);
        return builder;
    }

    @Test
    void attachmentsClaimExactlyOnceAndKeepTheirNativeLevel() throws Exception {
        var mail = mail(1, 600);
        route(25045, ids("CKKJBDGIIID", 10, 0, 0, 999));
        var result = reply(PacketGetMailItemRsp.class, 28739, "DNDCAAANPKH");
        assertEquals(List.of(0), field(result, 3));
        var item = (DynamicMessage) ((List<?>) field(result, 11)).get(0);
        assertEquals(ITEM, field(item, 1));
        assertEquals(5, field(item, 2));
        assertEquals(20, field(item, 3));
        assertTrue(mail.isAttachmentGot);
        assertEquals(5, player.inventory.granted);
        var change = reply(PacketMailChangeNotify.class, 5697, "MKILIBLJLKL");
        var updated = (DynamicMessage) ((List<?>) field(change, 1)).get(0);
        assertTrue((Boolean) field(updated, 12));
        assertEquals(1, ((Descriptors.EnumValueDescriptor) field(updated, 15)).getNumber());
        route(25045, ids("CKKJBDGIIID", 10, 0));
        assertEquals(5, player.inventory.granted);
    }

    @Test
    void readAndStarRequestsIgnoreStaleIdsAndUpdateTheSameMail() throws Exception {
        var mail = mail(1, 600);
        route(23609, ids("LKPFDGNPOOM", 2, 999, 0));
        assertTrue(mail.isRead);
        var request = ids("ILMLIEPGKAN", 7, 999, 0);
        request.setField(request.getDescriptorForType().findFieldByNumber(5), true);
        route(5938, request);
        assertEquals(1, mail.importance);
        var updated =
                (DynamicMessage)
                        ((List<?>) field(reply(PacketMailChangeNotify.class, 5697, "MKILIBLJLKL"), 1)).get(0);
        assertEquals(1, field(updated, 10));
        assertTrue((Boolean) field(updated, 11));
    }
}
