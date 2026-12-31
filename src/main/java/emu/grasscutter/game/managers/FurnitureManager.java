package emu.grasscutter.game.managers;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.home.FurnitureMakeSlotItem;
import emu.grasscutter.game.home.GameHome;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.net.proto.FurnitureMakeDataOuterClass.FurnitureMakeData;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.proto.ItemParamOuterClass.ItemParam;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.packet.send.*;
import emu.grasscutter.utils.Utils;
import java.util.*;

public class FurnitureManager extends BasePlayerManager {

    public FurnitureManager(Player player) {
        super(player);
    }

    public void onLogin() {
        notifyUnlockFurniture();
        notifyUnlockFurnitureSuite();
    }

    public void notifyUnlockFurniture() {
        player
                .getSession()
                .send(new PacketUnlockedFurnitureFormulaDataNotify(player.getUnlockedFurniture()));
    }

    public void notifyUnlockFurnitureSuite() {
        player
                .getSession()
                .send(new PacketUnlockedFurnitureSuiteDataNotify(player.getUnlockedFurnitureSuite()));
    }

    public boolean unlockFurnitureFormula(int id) {
        if (!player.getUnlockedFurniture().add(id)) {
            return false; // Already unlocked!
        }
        notifyUnlockFurniture();
        return true;
    }

    public boolean unlockFurnitureSuite(int id) {
        if (!player.getUnlockedFurnitureSuite().add(id)) {
            return false; // Already unlocked!
        }
        notifyUnlockFurnitureSuite();
        return true;
    }

    private boolean collecting;

    private List<FurnitureMakeSlotItem> slots(GameHome home) {
        var slots = home.getFurnitureMakeSlotItemList();
        // Legacy saves assigned index zero to every slot. Preserve valid IDs across removals.
        int next = Math.max(1, home.getNextFurnitureIndex());
        for (var slot : slots) if (slot != null) next = Math.max(next, slot.getIndex() + 1);
        var used = new HashSet<Integer>();
        boolean changed = slots.removeIf(Objects::isNull);
        for (var slot : slots) {
            if (slot.getIndex() < 0 || !used.add(slot.getIndex())) {
                slot.setIndex(next++);
                changed = true;
            }
        }
        home.setNextFurnitureIndex(next);
        if (changed) home.save();
        return slots;
    }

    public synchronized void startMake(int makeId, int avatarId) {
        var makeData = GameData.getFurnitureMakeConfigDataMap().get(makeId);
        var home = player.getHome();
        if (makeData == null || makeData.getCount() <= 0 || makeData.getMakeTime() < 0
                || makeData.getMaterialItems() == null
                || !GameData.getItemDataMap().containsKey(makeData.getFurnitureItemID())
                || GameData.getItemDataMap().get(makeData.getFurnitureItemID()).getItemType() != ItemType.ITEM_FURNITURE
                || home == null || home.getLevelData() == null || home.getOwnerUid() != player.getUid()) {
            player
                    .getSession()
                    .send(
                            new PacketFurnitureMakeStartRsp(Retcode.RET_FURNITURE_MAKE_CONFIG_ERROR_VALUE, null));
            return;
        }

        // check slot count
        if (player.getHome().getLevelData().getFurnitureMakeSlotCount()
                <= slots(home).size()) {
            player
                    .getSession()
                    .send(new PacketFurnitureMakeStartRsp(Retcode.RET_FURNITURE_MAKE_SLOT_FULL_VALUE, null));
            return;
        }

        // pay items first
        if (!player.getInventory().payItems(makeData.getMaterialItems())) {
            player
                    .getSession()
                    .send(
                            new PacketFurnitureMakeStartRsp(
                                    Retcode.RET_HOME_FURNITURE_COUNT_NOT_ENOUGH_VALUE, null));
            return;
        }

        var furnitureSlot =
                FurnitureMakeSlotItem.of()
                        .index(home.getNextFurnitureIndex())
                        .avatarId(avatarId)
                        .makeId(makeId)
                        .beginTime(Utils.getCurrentSeconds())
                        .durTime(makeData.getMakeTime())
                        .build();

        home.setNextFurnitureIndex(home.getNextFurnitureIndex() + 1);
        // add furniture make task
        player.getHome().getFurnitureMakeSlotItemList().add(furnitureSlot);
        player
                .getSession()
                .send(
                        new PacketFurnitureMakeStartRsp(
                                Retcode.RET_SUCC_VALUE,
                                player.getHome().getFurnitureMakeSlotItemList().stream()
                                        .map(FurnitureMakeSlotItem::toProto)
                                        .toList()));

        player.getHome().save();
    }

    public synchronized void queryStatus() {
        var home = player.getHome();
        if (home != null) slots(home);
        player.sendPacket(new PacketFurnitureMakeRsp(home));
    }

    public synchronized void take(int index, int makeId, boolean fast) {
        collect(index, makeId, fast, false);
    }

    public synchronized void takeAll() {
        collect(0, 0, false, true);
    }

    private void reply(boolean all, int makeId, Retcode result, List<ItemParam> items,
            List<Integer> recipes, List<FurnitureMakeSlotItem> remaining) {
        List<FurnitureMakeData> queue = remaining.stream().map(FurnitureMakeSlotItem::toProto).toList();
        player.sendPacket(all ? new PacketTakeFurnitureMakeAllRsp(result, recipes, items, queue)
                : new PacketTakeFurnitureMakeRsp(result.getNumber(), makeId, items, queue));
    }

    private void collect(int index, int makeId, boolean fast, boolean all) {
        var home = player.getHome();
        if (home == null || home.getOwnerUid() != player.getUid() || collecting) {
            reply(all, makeId, Retcode.RET_FAIL, List.of(), List.of(), List.of());
            return;
        }
        var queue = slots(home);
        var selected = new ArrayList<FurnitureMakeSlotItem>();
        var outputs = new ArrayList<GameItem>();
        int now = Utils.getCurrentSeconds();
        int cost = 0;
        for (var slot : queue) {
            if (!all && (slot.getIndex() != index || slot.getMakeId() != makeId)) continue;
            boolean finished = (long) slot.getBeginTime() + slot.getDurTime() <= now;
            if (!finished && !fast) continue;
            var data = GameData.getFurnitureMakeConfigDataMap().get(slot.getMakeId());
            var item = data == null ? null : GameData.getItemDataMap().get(data.getFurnitureItemID());
            if (item == null || data.getCount() <= 0 || item.getItemType() != ItemType.ITEM_FURNITURE
                    || home.getLevelData() == null || !RewardGrant.append(outputs, item.getId(), data.getCount())) {
                reply(all, makeId, Retcode.RET_FURNITURE_MAKE_CONFIG_ERROR, List.of(), List.of(), queue);
                return;
            }
            if (!finished) cost = Math.max(1, data.getQuickFetchMaterialNum());
            selected.add(slot);
        }
        if (selected.isEmpty()) {
            reply(all, makeId, Retcode.RET_FURNITURE_MAKE_UNFINISH, List.of(), List.of(), queue);
            return;
        }
        // The first item can become the live stack when two slots make the same furniture.
        var received = outputs.stream().map(GameItem::toItemParam).toList();
        var inventory = player.getInventory();
        collecting = true;
        try {
            synchronized (inventory) {
                if (!InventoryCapacity50.canReceive(inventory, outputs)) {
                    reply(all, makeId, Retcode.RET_ITEM_EXCEED_LIMIT, List.of(), List.of(), queue);
                    return;
                }
                if (cost > 0 && !inventory.payItem(107013, cost)) {
                    reply(all, makeId, Retcode.RET_FURNITURE_MAKE_UNFINISH, List.of(), List.of(), queue);
                    return;
                }
                inventory.addItems(outputs, ActionReason.FurnitureMakeTake);
                queue.removeAll(selected);
            }
            int exp = 0;
            for (var slot : selected) {
                if (home.getCompletedFurnitureRecipes().add(slot.getMakeId()))
                    exp += GameData.getFurnitureMakeConfigDataMap().get(slot.getMakeId()).getExp();
            }
            if (exp > 0) home.addExp(player, exp);
            home.save();
            reply(all, makeId, Retcode.RET_SUCC, received,
                    selected.stream().map(FurnitureMakeSlotItem::getMakeId).toList(), queue);
        } finally {
            collecting = false;
        }
    }
}
