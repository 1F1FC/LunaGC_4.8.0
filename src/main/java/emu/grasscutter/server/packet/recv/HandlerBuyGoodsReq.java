package emu.grasscutter.server.packet.recv;

import emu.grasscutter.data.GameData;
import emu.grasscutter.data.common.ItemParamData;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.inventory.InventoryCapacity50;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.game.shop.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.BuyGoodsReqOuterClass;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketBuyGoodsRsp;
import emu.grasscutter.utils.Utils;
import java.util.*;
import java.util.stream.Stream;

@Opcodes(PacketOpcodes.BuyGoodsReq)
public class HandlerBuyGoodsReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        BuyGoodsReqOuterClass.BuyGoodsReq buyGoodsReq =
                BuyGoodsReqOuterClass.BuyGoodsReq.parseFrom(payload);
        if (buyGoodsReq.getBuyCount() <= 0) {
            session.send(new PacketBuyGoodsRsp(Retcode.RET_GOODS_BUY_NUM_ERROR_VALUE));
            return;
        }
        List<ShopInfo> configShop =
                session.getServer().getShopSystem().getShopData().get(buyGoodsReq.getShopType());
        if (configShop == null) {
            session.send(new PacketBuyGoodsRsp(Retcode.RET_GOODS_NOT_EXIST_VALUE));
            return;
        }

        // Don't trust your users' input
        var player = session.getPlayer();
        List<Integer> targetShopGoodsId = List.of(buyGoodsReq.getGoods().getGoodsId());
        for (int goodsId : targetShopGoodsId) {
            Optional<ShopInfo> sg2 =
                    configShop.stream().filter(x -> x.getGoodsId() == goodsId).findFirst();
            if (sg2.isEmpty()) {
                session.send(new PacketBuyGoodsRsp(Retcode.RET_GOODS_NOT_EXIST_VALUE));
                return;
            }
            ShopInfo sg = sg2.get();

            // Validate the reward before payment or purchase-limit changes.
            var goods = sg.getGoodsItem();
            var data = goods == null ? null : GameData.getItemDataMap().get(goods.getId());
            long count = goods == null ? 0 : (long) goods.getCount() * buyGoodsReq.getBuyCount();
            if (data == null || goods.getCount() <= 0 || count <= 0 || count > Integer.MAX_VALUE) {
                session.send(new PacketBuyGoodsRsp(Retcode.RET_GOODS_NOT_EXIST_VALUE));
                return;
            }
            var item = new GameItem(data, (int) count);
            if (item.getCount() != count
                    || !InventoryCapacity50.canReceive(player.getInventory(), List.of(item))) {
                session.send(new PacketBuyGoodsRsp(Retcode.RET_ITEM_EXCEED_LIMIT_VALUE));
                return;
            }

            int currentTs = Utils.getCurrentSeconds();
            ShopLimit shopLimit = player.getGoodsLimit(sg.getGoodsId());
            int bought = 0;
            if (shopLimit != null) {
                if (currentTs > shopLimit.getNextRefreshTime()) {
                    shopLimit.setNextRefreshTime(ShopSystem.getShopNextRefreshTime(sg));
                } else {
                    bought = shopLimit.getHasBoughtInPeriod();
                }
                player.save();
            }

            if (((long) bought + buyGoodsReq.getBuyCount() > sg.getBuyLimit()) && sg.getBuyLimit() != 0) {
                session.send(new PacketBuyGoodsRsp(Retcode.RET_GOODS_BUY_NUM_NOT_ENOUGH_VALUE));
                return;
            }

            List<ItemParamData> costs =
                    new ArrayList<ItemParamData>(
                            sg.getCostItemList() == null ? List.of() : sg.getCostItemList());
            costs.add(new ItemParamData(202, sg.getScoin()));
            costs.add(new ItemParamData(201, sg.getHcoin()));
            costs.add(new ItemParamData(203, sg.getMcoin()));
            var totals = new LinkedHashMap<Integer, Long>();
            for (var cost : costs) {
                if (cost == null || cost.getCount() < 0) {
                    session.send(new PacketBuyGoodsRsp(Retcode.RET_GOODS_NOT_EXIST_VALUE));
                    return;
                }
                long total =
                        totals.merge(
                                cost.getId(), (long) cost.getCount() * buyGoodsReq.getBuyCount(), Long::sum);
                if (total > Integer.MAX_VALUE) {
                    session.send(new PacketBuyGoodsRsp(Retcode.RET_GOODS_BUY_NUM_ERROR_VALUE));
                    return;
                }
            }
            var payment =
                    totals.entrySet().stream()
                            .filter(entry -> entry.getValue() > 0)
                            .map(entry -> new ItemParamData(entry.getKey(), entry.getValue().intValue()))
                            .toList();
            if (!player.getInventory().payItems(payment)) {
                session.send(new PacketBuyGoodsRsp(Retcode.RET_GOODS_MATERIAL_NOT_ENOUGH_VALUE));
                return;
            }

            player.addShopLimit(
                    sg.getGoodsId(), buyGoodsReq.getBuyCount(), ShopSystem.getShopNextRefreshTime(sg));
            player
                    .getInventory()
                    .addItem(
                            item, ActionReason.Shop, true); // fix: not notify when got virtual item from shop
            emu.grasscutter.game.player.InvestigationProgress50.record(
                    player, "TRIGGER_BUY_SHOP_GOODS", sg.getGoodsId(), buyGoodsReq.getBuyCount());
            session.send(
                    new PacketBuyGoodsRsp(
                            buyGoodsReq.getShopType(),
                            player.getGoodsLimit(sg.getGoodsId()).getHasBoughtInPeriod(),
                            Stream.of(buyGoodsReq.getGoods())
                                    .filter(x -> x.getGoodsId() == goodsId)
                                    .findFirst()
                                    .get()));
        }

        player.save();
    }
}
