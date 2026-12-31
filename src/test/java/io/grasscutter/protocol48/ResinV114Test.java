package io.grasscutter.protocol48;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;
import static emu.grasscutter.game.props.PlayerProperty.PROP_PLAYER_RESIN;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.protobuf.DescriptorProtos.FileDescriptorSet;
import com.google.protobuf.Descriptors.FileDescriptor;
import com.google.protobuf.DynamicMessage;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.config.ConfigContainer.GameOptions.ResinOptions;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.game.battlepass.BattlePassManager;
import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.entity.gadget.GadgetChest;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.inventory.ItemType;
import emu.grasscutter.game.managers.ResinManager;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.ItemUseAction.ItemUseAddItem;
import emu.grasscutter.game.props.ItemUseAction.UseItemParams;
import emu.grasscutter.game.props.ItemUseTarget;
import emu.grasscutter.game.props.WatcherTriggerType;
import emu.grasscutter.game.systems.InventorySystem;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.packet.PacketHandler;
import emu.grasscutter.net.proto.GadgetInteractRspOuterClass.GadgetInteractRsp;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.scripts.data.SceneBossChest;
import emu.grasscutter.scripts.data.SceneGadget;
import emu.grasscutter.server.game.GameServerPacketHandler;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.recv.HandlerBuyResinReq;
import emu.grasscutter.server.packet.send.*;
import emu.grasscutter.utils.Utils;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.*;
import org.junit.jupiter.api.*;

class ResinV114Test {
    private static FileDescriptor nativeSchema;
    private ResinOptions saved;
    private ItemData oldItem;
    private TestPlayer player;
    private ResinManager resin;

    static class TestPlayer extends Player {
        final List<BasePacket> packets = new ArrayList<>();
        int spent;
        final BattlePassManager pass =
                new BattlePassManager(this) {
                    @Override
                    public void triggerMission(WatcherTriggerType type, int id, int count) {
                        if (type == WatcherTriggerType.TRIGGER_COST_MATERIAL && id == 106) spent += count;
                    }
                };

        @Override
        public BattlePassManager getBattlePassManager() {
            return pass;
        }

        @Override
        public void sendPacket(BasePacket packet) {
            packets.add(packet);
        }

        @Override
        public void save() {
            /* In-memory player. */
        }
    }

    @BeforeAll
    static void init() throws Exception {
        assertNotNull(Grasscutter.getConfig());
        try (var in = ResinV114Test.class.getResourceAsStream("/protocol48/all-native-v78.pb")) {
            nativeSchema =
                    FileDescriptor.buildFrom(
                            FileDescriptorSet.parseFrom(in).getFile(0), new FileDescriptor[0]);
        }
    }

    @BeforeEach
    void setup() {
        saved = GAME_OPTIONS.resinOptions;
        GAME_OPTIONS.resinOptions = new ResinOptions();
        GAME_OPTIONS.resinOptions.resinUsage = true;
        GAME_OPTIONS.resinOptions.cap = 200;
        var data = new Gson().fromJson("{\"id\":106,\"itemType\":\"ITEM_VIRTUAL\"}", ItemData.class);
        oldItem = GameData.getItemDataMap().put(106, data);
        player = new TestPlayer();
        player.setNickname("resin");
        player.setProperty(PROP_PLAYER_RESIN, 160, false);
        resin = player.getResinManager();
    }

    @AfterEach
    void cleanup() {
        GAME_OPTIONS.resinOptions = saved;
        if (oldItem == null) GameData.getItemDataMap().remove(106);
        else GameData.getItemDataMap().put(106, oldItem);
    }

    private void login() {
        resin.onPlayerLogin();
        player.sendPacket(new PacketPlayerDataNotify(player));
        player.sendPacket(new PacketResinChangeNotify(player));
    }

    private void assertProperty(Class<?> type, int opcode, String name, int mapTag, int value)
            throws Exception {
        var msg = wire(type, opcode, name);
        var entries = (List<?>) field(msg, mapTag);
        var prop =
                entries.stream()
                        .map(DynamicMessage.class::cast)
                        .filter(e -> field(e, 1).equals(10020))
                        .findFirst()
                        .orElseThrow();
        var amount = (DynamicMessage) field(prop, 2);
        assertEquals(value, ((Number) field(amount, 2)).intValue());
        assertEquals(value, ((Number) field(amount, 4)).intValue());
    }

    private int balance() {
        return player.getProperty(PROP_PLAYER_RESIN);
    }

    private DynamicMessage wire(Class<?> packetClass, int opcode, String name) throws Exception {
        var packet =
                player.packets.stream().filter(packetClass::isInstance).reduce((a, b) -> b).orElseThrow();
        var nativePacket = Protocol48.outbound(packet);
        assertNotNull(nativePacket);
        assertEquals(opcode, nativePacket.getOpcode());
        var result =
                DynamicMessage.parseFrom(nativeSchema.findMessageTypeByName(name), nativePacket.getData());
        assertTrue(result.getUnknownFields().asMap().isEmpty());
        return result;
    }

    private static Object field(DynamicMessage message, int number) {
        return message.getField(message.getDescriptorForType().findFieldByNumber(number));
    }

    private void assertNotification(int count, int next, int bought) throws Exception {
        var msg = wire(PacketResinChangeNotify.class, 4698, "FNMGMFNOELM");
        assertEquals(count, field(msg, 5));
        assertEquals(next, field(msg, 11));
        assertEquals(bought, field(msg, 15));
    }

    @Test
    void defaultsEnableEightMinuteRecovery() {
        var options = new ResinOptions();
        assertTrue(options.resinUsage);
        assertEquals(200, options.cap);
        assertEquals(480, options.rechargeTime);
    }

    @Test
    void previouslyFrozenBalanceStartsClockAndSpendingDoesNotRestartIt() throws Exception {
        int now = Utils.getCurrentSeconds();
        login();
        int next = player.getNextResinRefresh();
        assertEquals(160, balance());
        assertTrue(next >= now + 480 && next <= Utils.getCurrentSeconds() + 480);
        assertNotification(160, next, 0);
        player.setNextResinRefresh(now + 17);
        assertTrue(resin.useResin(20));
        assertEquals(140, balance());
        assertEquals(20, player.spent);
        assertNotification(140, now + 17, 0);
        assertProperty(PacketPlayerPropNotify.class, 4092, "DABHCHLMDGM", 13, 140);
        assertFalse(resin.useResin(141));
        assertEquals(140, balance());
        assertEquals(20, player.spent);
        assertTrue(resin.useResin(140));
        assertEquals(0, balance());
        login();
        assertEquals(0, balance());
        assertNotification(0, now + 17, 0);
    }

    @Test
    void offlineCatchUpKeepsRemainderAndStopsAtNaturalCap() throws Exception {
        int due = Utils.getCurrentSeconds() - 2 * 480 - 12;
        player.setNextResinRefresh(due);
        login();
        assertEquals(163, balance());
        assertNotification(163, due + 3 * 480, 0);
        assertProperty(PacketPlayerDataNotify.class, 26955, "CGLHFBHGAGO", 2, 163);
        int sent = player.packets.size();
        resin.rechargeResin();
        assertEquals(sent, player.packets.size());
        player.setNextResinRefresh(due - 100 * 480);
        resin.rechargeResin();
        assertEquals(200, balance());
        assertNotification(200, 0, 0);
    }

    @Test
    void staleTimerCannotRemoveOvercapRefills() {
        player.setProperty(PROP_PLAYER_RESIN, 220, false);
        player.setNextResinRefresh(Utils.getCurrentSeconds() - 1);
        resin.rechargeResin();
        assertEquals(220, balance());
        assertEquals(0, player.getNextResinRefresh());
        assertTrue(resin.useResin(20));
        assertEquals(0, player.getNextResinRefresh());
        assertTrue(resin.useResin(20));
        assertTrue(player.getNextResinRefresh() > Utils.getCurrentSeconds());
    }

    @Test
    void fragileResinCanExceedNaturalCapButCannotWasteItems() throws Exception {
        var refill = new ItemUseAddItem(new String[] {"106", "60"});
        var params = new UseItemParams(player, ItemUseTarget.ITEM_USE_TARGET_NONE);
        params.usedItemId = 107009;
        login();
        assertTrue(refill.useItem(params));
        assertEquals(220, balance());
        assertNotification(220, 0, 0);
        params.usedItemId = 107012;
        params.count = 2;
        assertTrue(refill.useItem(params));
        assertEquals(340, balance());
        player.setProperty(PROP_PLAYER_RESIN, 1940, false);
        assertFalse(refill.useItem(params));
        assertEquals(1940, balance());
        params.count = 1;
        assertTrue(refill.useItem(params));
        assertEquals(2000, balance());
        assertFalse(refill.useItem(params));
    }

    @Test
    void purchaseRequestCostAndNativeResponse() throws Exception {
        assertEquals(4875, Protocol48.opcode("BuyResinReq"));
        player.setPrimogems(250);
        var session =
                new GameSession(null) {
                    @Override
                    public Player getPlayer() {
                        return ResinV114Test.this.player;
                    }

                    @Override
                    public SessionState getState() {
                        return SessionState.ACTIVE;
                    }

                    @Override
                    public void send(BasePacket packet) {
                        ResinV114Test.this.player.sendPacket(packet);
                    }
                };
        var router = NativeProtocolFixture.allocate(GameServerPacketHandler.class);
        NativeProtocolFixture.set(
                router,
                GameServerPacketHandler.class,
                "handlers",
                new Int2ObjectOpenHashMap<PacketHandler>());
        router.registerPacketHandler(HandlerBuyResinReq.class);
        router.handle(session, 4875, new byte[0], new byte[0]);
        assertEquals(220, balance());
        assertEquals(200, player.getPrimogems());
        assertNotification(220, 0, 1);
        var response = wire(PacketBuyResinRsp.class, 26616, "IHDPAOGENGJ");
        assertEquals(220, field(response, 10));
        assertEquals(0, field(response, 13));
        assertEquals(0, resin.buy());
        assertEquals(100, player.getPrimogems());
        assertEquals(280, balance());
        assertNotification(280, 0, 2);
    }

    @Test
    void failedPurchaseDoesNotDeductCurrencyOrIncrementCount() {
        player.setPrimogems(49);
        assertEquals(Retcode.RET_HCOIN_NOT_ENOUGH_VALUE, resin.buy());
        player.setPrimogems(200);
        player.setProperty(PROP_PLAYER_RESIN, 1990, false);
        assertEquals(Retcode.RET_RESIN_EXCEED_LIMIT_VALUE, resin.buy());
        assertEquals(1990, balance());
        assertEquals(0, player.getResinBuyCount());
        player.setResinBuyCount(6);
        assertEquals(Retcode.RET_RESIN_BOUGHT_COUNT_EXCEEDED_VALUE, resin.buy());
        assertEquals(200, player.getPrimogems());
    }

    @Test
    void tickingRepairsMissingTimerAndOnlyGrantsWhenDue() throws Exception {
        resin.rechargeResin();
        int next = player.getNextResinRefresh();
        assertTrue(next > Utils.getCurrentSeconds());
        assertNotification(160, next, 0);
        player.setNextResinRefresh(Utils.getCurrentSeconds());
        resin.rechargeResin();
        assertEquals(161, balance());
        assertNotification(161, player.getNextResinRefresh(), 0);
        assertTrue(player.getNextResinRefresh() > Utils.getCurrentSeconds());
    }

    @Test
    void customCapAndDailyResetPreserveBalanceAndDeadline() throws Exception {
        GAME_OPTIONS.resinOptions.cap = 165;
        GAME_OPTIONS.resinOptions.rechargeTime = 90;
        int next = Utils.getCurrentSeconds() - 91;
        player.setNextResinRefresh(next);
        player.setResinBuyCount(3);
        login();
        assertNotification(162, next + 180, 3);
        resin.resetBuyCount(true);
        assertNotification(162, next + 180, 0);
        player.setNextResinRefresh(next - 180);
        resin.rechargeResin();
        assertNotification(165, 0, 0);
    }

    @Test
    void inventoryCostAndRefillKeepPartialInterval() throws Exception {
        int next = Utils.getCurrentSeconds() + 121;
        player.setNextResinRefresh(next);
        assertTrue(player.getInventory().payItem(106, 40));
        assertEquals(120, balance());
        assertFalse(player.getInventory().payItem(106, 121));
        assertTrue(player.getInventory().addItem(106, 60));
        assertEquals(180, balance());
        assertNotification(180, next, 0);
        assertEquals(40, player.spent);
        assertTrue(player.packets.stream().noneMatch(PacketStoreItemChangeNotify.class::isInstance));
    }

    @Test
    void duePointIsSpendableBeforeNextTick() {
        player.setProperty(PROP_PLAYER_RESIN, 19, false);
        int due = Utils.getCurrentSeconds() - 2;
        player.setNextResinRefresh(due);
        assertTrue(resin.useResin(20));
        assertEquals(0, balance());
        assertEquals(due + 480, player.getNextResinRefresh());
        assertEquals(20, player.spent);
    }

    @Test
    void failedRefillKeepsTheActualInventoryStack() {
        String use = "{\"useOp\":\"ITEM_USE_ADD_ITEM\",\"useParam\":[\"106\",\"60\"]}";
        var data =
                new Gson()
                        .fromJson(
                                "{\"id\":107009,\"itemType\":\"ITEM_MATERIAL\",\"stackLimit\":2000,\"itemUse\":["
                                        + use
                                        + "]}",
                                ItemData.class);
        data.onLoad();
        var item = new GameItem(data, 2);
        item.setOwner(player);
        var inventory = player.getInventory();
        inventory.getItems().put(item.getGuid(), item);
        inventory.getInventoryTab(ItemType.ITEM_MATERIAL).onAddItem(item);
        var system = new InventorySystem(null);
        player.setProperty(PROP_PLAYER_RESIN, 1940, false);
        assertNull(system.useItem(player, 0, item.getGuid(), 2, 0, false));
        assertEquals(2, item.getCount());
        assertEquals(1940, balance());
        assertSame(item, system.useItem(player, 0, item.getGuid(), 1, 0, false));
        assertEquals(1, item.getCount());
        assertEquals(2000, balance());
    }

    @Test
    void fullBagPreservesResinAndAllowsChestRetry() throws Exception {
        var gadget = NativeProtocolFixture.allocate(EntityGadget.class);
        var meta = new SceneGadget();
        meta.boss_chest = new SceneBossChest();
        meta.boss_chest.resin = 40;
        gadget.setMetaGadget(meta);
        var chest = new GadgetChest(gadget);
        var data = new Gson().fromJson(
                "{\"id\":9001,\"stackLimit\":100,\"itemType\":\"ITEM_MATERIAL\",\"materialType\":\"MATERIAL_MATERIAL\"}",
                ItemData.class);
        data.onLoad();
        GameItem item = new GameItem(data, 4) { @Override public void save() {} };
        var inventory = player.getInventory();
        var tab = inventory.getInventoryTab(ItemType.ITEM_MATERIAL);
        inventory.createInventoryTab(ItemType.ITEM_MATERIAL, new emu.grasscutter.game.inventory.MaterialInventoryTab(0));
        assertFalse(chest.claimDrops(player, List.of(item), false));
        var error = GadgetInteractRsp.parseFrom(player.packets.get(player.packets.size() - 1).getData());
        assertEquals(Retcode.RET_ITEM_EXCEED_LIMIT_VALUE, error.getRetcode());
        assertEquals(160, balance());
        assertEquals(0, player.spent);
        inventory.createInventoryTab(ItemType.ITEM_MATERIAL, tab);
        assertTrue(chest.claimDrops(player, List.of(item), false));
        assertEquals(4, tab.getItemCountById(9001));
        assertEquals(120, balance());
        assertEquals(40, player.spent);
    }

    @Test
    void bossAndBlossomOnlyChargeForAvailableRewards() throws Exception {
        var gadget = NativeProtocolFixture.allocate(EntityGadget.class);
        var meta = new SceneGadget();
        meta.boss_chest = new SceneBossChest();
        meta.boss_chest.resin = 40;
        gadget.setMetaGadget(meta);
        var chest = new GadgetChest(gadget);
        var rewards = List.of(new GameItem(106, 1));
        assertFalse(chest.payRewardCost(player, List.of(), false));
        assertEquals(160, balance());
        assertTrue(chest.payRewardCost(player, rewards, false));
        assertEquals(120, balance());
        meta.boss_chest.resin = 20;
        assertFalse(chest.payRewardCost(player, rewards, true));
        assertEquals(120, balance());
        assertTrue(chest.payRewardCost(player, rewards, false));
        assertEquals(100, balance());
        assertEquals(60, player.spent);
        player.setProperty(PROP_PLAYER_RESIN, 19, false);
        assertFalse(chest.payRewardCost(player, rewards, false));
        assertEquals(19, balance());
        var error =
                GadgetInteractRsp.parseFrom(player.packets.get(player.packets.size() - 1).getData());
        assertEquals(Retcode.RET_RESIN_NOT_ENOUGH_VALUE, error.getRetcode());
    }

    @Test
    void noNegativeSpendOrOverflowCredit() {
        assertFalse(resin.useResin(-1));
        resin.addResin(-1);
        resin.addResin(Integer.MAX_VALUE);
        assertEquals(160, balance());
        assertEquals(0, player.spent);
    }

    @Test
    void explicitFreeModeDoesNotChargeForRefills() {
        GAME_OPTIONS.resinOptions.resinUsage = false;
        GAME_OPTIONS.resinOptions.cap = 175;
        login();
        player.setPrimogems(200);
        assertTrue(resin.useResin(20));
        assertNotEquals(0, resin.buy());
        assertEquals(200, player.getPrimogems());
        assertEquals(175, balance());
        assertEquals(0, player.getNextResinRefresh());
    }
}
