package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.common.ItemParamData;
import emu.grasscutter.data.excels.ItemData;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.shop.*;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.*;
import emu.grasscutter.server.game.*;
import emu.grasscutter.server.packet.recv.HandlerBuyGoodsReq;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ShopPurchaseV92Test {
    static final int ITEM = 987654;
    MemoryPlayer player;
    MemorySession session;
    ShopInfo goods;
    ItemData previous;

    public static class MemoryPlayer extends Player {
        MemoryInventory inventory;
        List<BasePacket> packets;
        int limits, saves;

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        @Override
        public ShopLimit getGoodsLimit(int id) {
            return null;
        }

        @Override
        public void addShopLimit(int id, int count, int next) {
            limits++;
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
        int pays;

        MemoryInventory(Player player) {
            super(player);
        }

        @Override
        public boolean payItems(Iterable<ItemParamData> costs) {
            pays++;
            return false;
        }
    }

    public static class MemorySession extends GameSession {
        MemoryPlayer player;
        GameServer server;

        MemorySession() {
            super(null);
        }

        @Override
        public Player getPlayer() {
            return player;
        }

        @Override
        public GameServer getServer() {
            return server;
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
        player.inventory = new MemoryInventory(player);
        player.packets = new ArrayList<>();
        session = allocate(MemorySession.class);
        session.player = player;
        session.server = allocate(GameServer.class);
        var shops = allocate(ShopSystem.class);
        var map = new Int2ObjectOpenHashMap<List<ShopInfo>>();
        goods =
                new Gson()
                        .fromJson(
                                "{\"goodsId\":10,\"goodsItem\":{\"id\":"
                                        + ITEM
                                        + ",\"count\":1},\"scoin\":100,\"costItemList\":[]}",
                                ShopInfo.class);
        map.put(100, List.of(goods));
        set(shops, ShopSystem.class, "shopData", map);
        set(session.server, GameServer.class, "shopSystem", shops);
        previous = GameData.getItemDataMap().remove(ITEM);
    }

    @AfterEach
    void restore() {
        if (previous == null) GameData.getItemDataMap().remove(ITEM);
        else GameData.getItemDataMap().put(ITEM, previous);
    }

    void request(int count) throws Exception {
        var request =
                BuyGoodsReqOuterClass.BuyGoodsReq.newBuilder()
                        .setShopType(100)
                        .setBuyCount(count)
                        .setGoods(ShopGoodsOuterClass.ShopGoods.newBuilder().setGoodsId(10));
        new HandlerBuyGoodsReq().handle(session, new byte[0], request.build().toByteArray());
        assertEquals(0, player.inventory.pays);
        assertEquals(0, player.limits);
        assertEquals(0, player.saves);
        assertEquals(1, player.packets.size());
        assertNotEquals(
                0,
                BuyGoodsRspOuterClass.BuyGoodsRsp.parseFrom(player.packets.get(0).getData()).getRetcode());
    }

    @Test
    void missingItemCannotChargeCurrencyOrUseStock() throws Exception {
        request(1);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void invalidQuantityCannotChangeInventory(int count) throws Exception {
        request(count);
    }

    @Test
    void overflowingRewardIsRejectedBeforePayment() throws Exception {
        var data =
                new Gson()
                        .fromJson(
                                "{\"id\":" + ITEM + ",\"stackLimit\":100,\"itemType\":\"ITEM_MATERIAL\"}",
                                ItemData.class);
        data.onLoad();
        GameData.getItemDataMap().put(ITEM, data);
        goods.setGoodsItem(new ItemParamData(ITEM, 2));
        request(Integer.MAX_VALUE);
    }
}
