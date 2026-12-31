package io.grasscutter.protocol48;

import static emu.grasscutter.game.props.PlayerProperty.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.mail.Mail;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.GetMailItemRspOuterClass.GetMailItemRsp;
import emu.grasscutter.net.proto.ItemAddHintNotifyOuterClass.ItemAddHintNotify;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.packet.send.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class RewardDeliveryV131Test {
    static class MemoryPlayer extends Player {
        final List<BasePacket> packets = new ArrayList<>();
        final List<Mail> mail = new ArrayList<>();
        int saves;
        int savedPrimogems;

        @Override public void save() {
            saves++;
            savedPrimogems = getPrimogems();
        }
        @Override public void sendPacket(BasePacket packet) { packets.add(packet); }
        @Override public void sendMail(Mail message) { mail.add(message); }
        @Override public Mail getMail(int id) { return mail.get(id); }
        @Override public int getMailId(Mail message) { return mail.indexOf(message); }
        @Override public boolean replaceMailByIndex(int id, Mail message) {
            mail.set(id, message);
            return true;
        }
    }

    private MemoryPlayer player;
    private ItemData oldPrimogem;

    @BeforeEach
    void setup() {
        assertNotNull(Grasscutter.getConfig());
        player = new MemoryPlayer();
        player.setNickname("reward");
        var data = new Gson().fromJson("{\"id\":201,\"itemType\":\"ITEM_VIRTUAL\"}", ItemData.class);
        oldPrimogem = GameData.getItemDataMap().put(201, data);
    }

    @AfterEach
    void restore() {
        if (oldPrimogem == null) GameData.getItemDataMap().remove(201);
        else GameData.getItemDataMap().put(201, oldPrimogem);
    }

    private void cardStartingDaysAgo(int days) {
        player.setMoonCard(true);
        player.setMoonCardDuration(30);
        player.setMoonCardStartTime(Date.from(
                LocalDate.now().minusDays(days).atStartOfDay(ZoneId.systemDefault()).toInstant()));
    }

    @Test
    void cardStartAndRenewalPayTodayOnceAndKeepTheRemainingDays() throws Exception {
        assertTrue(player.rechargeMoonCard());
        assertEquals(300, player.getCrystals());
        assertEquals(90, player.getPrimogems());
        assertEquals(30, player.getMoonCardRemainDays());
        assertTrue(player.rechargeMoonCard());
        player.getTodayMoonCard();
        assertEquals(600, player.getCrystals());
        assertEquals(90, player.getPrimogems());
        assertEquals(60, player.getMoonCardRemainDays());
        assertEquals(1, player.getMoonCardGetTimes().size());
        var hints = player.packets.stream().filter(PacketItemAddHintNotify.class::isInstance).toList();
        assertEquals(1, hints.size());
        var hint = ItemAddHintNotify.parseFrom(hints.get(0).getData());
        assertEquals(90, hint.getItemList(0).getCount());
        assertEquals(201, hint.getItemList(0).getItemId());
        assertEquals(22337, Protocol48.outbound(hints.get(0)).getOpcode());
    }

    @Test
    void loginAndTimerCannotDoublePayOrExtendCard() throws Exception {
        cardStartingDaysAgo(29);
        player.setMoonCardGetTimes(null);
        var pool = Executors.newFixedThreadPool(4);
        try {
            var tasks = new ArrayList<Future<?>>();
            for (int i = 0; i < 12; i++) tasks.add(pool.submit(player::getTodayMoonCard));
            for (var task : tasks) task.get(5, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(90, player.getPrimogems());
        assertEquals(1, player.getMoonCardRemainDays());
        assertEquals(1, player.saves);
        assertEquals(1, player.getMoonCardGetTimes().size());
    }

    @Test
    void expiredCardDoesNotPayEvenIfNoPreviousReceiptsExist() {
        cardStartingDaysAgo(30);
        player.getTodayMoonCard();
        assertFalse(player.inMoonCard());
        assertEquals(0, player.getMoonCardRemainDays());
        assertEquals(0, player.getPrimogems());
        assertTrue(player.getMoonCardGetTimes().isEmpty());
        assertEquals(1, player.saves);
    }

    @Test
    void failedCreditPreservesEligibilityAndAllowsRetry() {
        cardStartingDaysAgo(1);
        player.setProperty(PROP_PLAYER_HCOIN, Integer.MAX_VALUE - 89, false);
        player.getTodayMoonCard();
        assertEquals(Integer.MAX_VALUE - 89, player.getPrimogems());
        assertTrue(player.getMoonCardGetTimes().isEmpty());
        player.setProperty(PROP_PLAYER_HCOIN, 20, false);
        player.getTodayMoonCard();
        assertEquals(110, player.getPrimogems());
        assertEquals(29, player.getMoonCardRemainDays());
    }

    @Test
    void invalidRenewalDoesNotChangeBalanceOrDuration() {
        cardStartingDaysAgo(2);
        player.setMoonCardDuration(153);
        assertFalse(player.rechargeMoonCard());
        assertEquals(0, player.getCrystals());
        assertEquals(151, player.getMoonCardRemainDays());
        player.setMoonCardDuration(152);
        player.setProperty(PROP_PLAYER_MCOIN, Integer.MAX_VALUE, false);
        assertFalse(player.rechargeMoonCard());
        assertEquals(150, player.getMoonCardRemainDays());
        assertEquals(Integer.MAX_VALUE, player.getCrystals());
    }

    @ParameterizedTest
    @EnumSource(value = ActionReason.class, names = {"QuestReward", "DailyTaskHost"})
    void unrepeatableRewardsFallBackToOneClaimableMail(ActionReason reason) throws Exception {
        player.setProperty(PROP_PLAYER_HCOIN, Integer.MAX_VALUE - 15, false);
        RewardGrant.deliverCompletion(player, List.of(new GameItem(201, 10), new GameItem(201, 8)), reason);
        assertEquals(Integer.MAX_VALUE - 15, player.getPrimogems());
        assertEquals(1, player.mail.size());
        assertEquals(2, player.mail.get(0).itemList.size());
        var blocked = new PacketGetMailItemRsp(player, List.of(0));
        assertNotEquals(0, GetMailItemRsp.parseFrom(blocked.getData()).getRetcode());
        assertFalse(player.mail.get(0).isAttachmentGot);
        player.setProperty(PROP_PLAYER_HCOIN, 5, false);
        var claimed = new PacketGetMailItemRsp(player, List.of(0, 0));
        assertEquals(0, GetMailItemRsp.parseFrom(claimed.getData()).getRetcode());
        assertTrue(player.mail.get(0).isAttachmentGot);
        assertEquals(23, player.getPrimogems());
        new PacketGetMailItemRsp(player, List.of(0));
        assertEquals(23, player.getPrimogems());
    }

    @Test
    void availableSpacePaysCompletionImmediatelyWithoutMail() {
        RewardGrant.deliverCompletion(player, List.of(new GameItem(201, 10)), ActionReason.QuestReward);
        assertEquals(10, player.getPrimogems());
        assertTrue(player.mail.isEmpty());
        // Recording the item history also saves, before the new balance has been applied.
        assertEquals(10, player.savedPrimogems);
    }

    @Test
    void materialBagOverflowMailsBothItemsWithoutCreditingTheCurrencyFirst() {
        var data = new Gson().fromJson(
                "{\"id\":9001,\"stackLimit\":100,\"itemType\":\"ITEM_MATERIAL\",\"materialType\":\"MATERIAL_MATERIAL\"}",
                ItemData.class);
        data.onLoad();
        player.getInventory().createInventoryTab(ItemType.ITEM_MATERIAL, new MaterialInventoryTab(0));
        RewardGrant.deliverCompletion(player, List.of(new GameItem(201, 10), new GameItem(data, 4)),
                ActionReason.DailyTaskHost);
        assertEquals(0, player.getPrimogems());
        assertEquals(1, player.mail.size());
        assertEquals(List.of(201, 9001), player.mail.get(0).itemList.stream().map(i -> i.itemId).toList());
        assertEquals(List.of(10, 4), player.mail.get(0).itemList.stream().map(i -> i.itemCount).toList());
    }

    @Test
    void hintShowsOnlyReceivedQuantitiesAfterMaterialStacksMerge() throws Exception {
        var data = new Gson().fromJson(
                "{\"id\":9001,\"stackLimit\":100,\"itemType\":\"ITEM_MATERIAL\",\"materialType\":\"MATERIAL_MATERIAL\"}",
                ItemData.class);
        data.onLoad();
        var a = new GameItem(data, 5) { @Override public void save() {} };
        var b = new GameItem(data, 7) { @Override public void save() {} };
        assertTrue(RewardGrant.tryGrant(player.getInventory(), List.of(a,b), ActionReason.MailAttachment));
        assertEquals(12, player.getInventory().getInventoryTab(ItemType.ITEM_MATERIAL).getItemCountById(9001));
        var packet = player.packets.stream().filter(PacketItemAddHintNotify.class::isInstance).findFirst().orElseThrow();
        var hint = ItemAddHintNotify.parseFrom(packet.getData());
        assertEquals(5, hint.getItemList(0).getCount());
        assertEquals(7, hint.getItemList(1).getCount());
    }
}
