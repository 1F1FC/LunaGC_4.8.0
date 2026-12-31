package emu.grasscutter.game.entity.gadget;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.drop.DropSystem;
import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.entity.gadget.chest.BossChestInteractHandler;
import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.inventory.InventoryCapacity50;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.game.props.WatcherTriggerType;
import emu.grasscutter.net.proto.*;
import emu.grasscutter.net.proto.BossChestInfoOuterClass.BossChestInfo;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.InterOpTypeOuterClass.InterOpType;
import emu.grasscutter.net.proto.InteractTypeOuterClass.InteractType;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto.SceneGadgetInfoOuterClass.SceneGadgetInfo;
import emu.grasscutter.scripts.constants.ScriptGadgetState;
import emu.grasscutter.scripts.data.SceneGadget;
import emu.grasscutter.server.packet.send.*;
import java.util.List;

public class GadgetChest extends GadgetContent {

    public GadgetChest(EntityGadget gadget) {
        super(gadget);
    }

    /** Keep the inventory capacity check, resin payment and drop grant together. */
    public boolean claimDrops(Player player, List<GameItem> rewards, boolean condensed) {
        synchronized (player.getInventory()) {
            if (!payRewardCost(player, rewards, condensed)) return false;
            player.getInventory().addItems(rewards, ActionReason.OpenWorldBossChest);
            return true;
        }
    }

    public boolean payRewardCost(Player player, List<GameItem> rewards, boolean condensed) {
        Retcode error;
        if (rewards.isEmpty()) {
            error = Retcode.RET_SVR_ERROR;
        } else if (!InventoryCapacity50.canReceive(player.getInventory(), rewards)) {
            error = Retcode.RET_ITEM_EXCEED_LIMIT;
        } else {
            var manager = player.getResinManager();
            var meta = getGadget().getMetaGadget();
            if (meta == null || meta.boss_chest == null) return reject(player, Retcode.RET_SVR_ERROR);
            int cost = meta.boss_chest.resin;
            if (condensed ? cost == 20 && manager.useCondensedResin(1) : manager.useResin(cost)) {
                return true;
            }
            error = Retcode.RET_RESIN_NOT_ENOUGH;
        }
        return reject(player, error);
    }

    /**
     * @return Whether we should remove the gadget.
     */
    public boolean reject(Player player, Retcode result) {
        player.sendPacket(new PacketGadgetInteractRsp(getGadget(), InteractType.INTERACT_TYPE_OPEN_CHEST,
                InterOpType.INTER_OP_TYPE_FINISH, result));
        return false;
    }

    private boolean interacting;
    private boolean consumed;

    @Override
    public synchronized boolean onInteract(Player player, GadgetInteractReq req) {
        if (consumed || interacting) return reject(player, Retcode.RET_GADGET_STATUE_OPENED);
        interacting = true;
        try {
            consumed = open(player, req);
            return consumed;
        } finally {
            interacting = false;
        }
    }

    private boolean open(Player player, GadgetInteractReq req) {
        // A legacy chest may only have a JSON type and no scene script.
        if (Grasscutter.getConfig().server.game.enableScriptInBigWorld && getGadget().getMetaGadget() != null) {
            SceneGadget chest = getGadget().getMetaGadget();
            DropSystem dropSystem = player.getServer().getDropSystem();
            if (chest.boss_chest != null && chest.drop_tag != null) {
                // Boss chest drop
                // TODO:check for blossom chests
                if (req.getOpType() == InterOpType.INTER_OP_TYPE_START) {
                    // Two steps
                    player.sendPacket(
                            new PacketGadgetInteractRsp(
                                    getGadget(),
                                    InteractType.INTERACT_TYPE_OPEN_CHEST,
                                    InterOpType.INTER_OP_TYPE_START));
                    return false;
                }
                // TODO:check for take_num.(some boss rewards can only be claimed once a week.). Handle boss
                // respawn.
                var rewards = dropSystem.rollBossChestDrop(chest.drop_tag, player);
                if (!rewards.isEmpty()) {
                    if (!claimDrops(player, rewards, false)) return false;
                    player.sendPacket(new PacketGadgetAutoPickDropInfoNotify(rewards));
                    player
                            .getBattlePassManager()
                            .triggerMission(
                                    WatcherTriggerType.TRIGGER_WORLD_BOSS_REWARD,
                                    chest.boss_chest.monster_config_id,
                                    1);
                    getGadget().updateState(ScriptGadgetState.ChestOpened);
                    emu.grasscutter.game.player.InvestigationProgress50.recordChest(player,getGadget());
                    player.sendPacket(
                            new PacketGadgetInteractRsp(
                                    this.getGadget(),
                                    InteractTypeOuterClass.InteractType.INTERACT_TYPE_OPEN_CHEST,
                                    InterOpType.INTER_OP_TYPE_FINISH));
                    return true;
                }
                // if failed,fallback to legacy drop system.
            } else {
                // Normal chest drop
                // only the owner of the world can open chests.
                if (player != player.getWorld().getHost()) return reject(player, Retcode.RET_FAIL);
                boolean status = false;
                if (chest.drop_tag != null) {
                    status = dropSystem.handleChestDrop(chest.drop_tag, chest.level, getGadget());
                } else if (chest.chest_drop_id != 0) {
                    status = dropSystem.handleChestDrop(chest.chest_drop_id, chest.drop_count, getGadget());
                }

                if (status) {
                    getGadget().updateState(ScriptGadgetState.ChestOpened);
                    emu.grasscutter.game.player.InvestigationProgress50.recordChest(player,getGadget());
                    player.sendPacket(
                            new PacketGadgetInteractRsp(
                                    getGadget(),
                                    InteractType.INTERACT_TYPE_OPEN_CHEST,
                                    InterOpType.INTER_OP_TYPE_FINISH));
                    player.sendPacket(
                            new PacketWorldChestOpenNotify(
                                    getGadget().getGroupId(), player.getSceneId(), chest.config_id));
                    return true;
                }
                // if failed,fallback to legacy drop system.
            }
            Grasscutter.getLogger()
                    .warn(
                            "Can not solve chest drop: chest_drop_id = {} , drop_tag = {}.Fallback to legacy drop system.",
                            chest.chest_drop_id,
                            chest.drop_tag);
        }

        // Legacy chest drop system
        var chestInteractHandlerMap =
                getGadget()
                        .getScene()
                        .getWorld()
                        .getServer()
                        .getWorldDataSystem()
                        .getChestInteractHandlerMap();
        var handler = chestInteractHandlerMap.get(getGadget().getGadgetData().getJsonName());
        if (handler == null) {
            Grasscutter.getLogger()
                    .warn(
                            "Could not found the handler of this type of Chests {}",
                            getGadget().getGadgetData().getJsonName());
            return reject(player, Retcode.RET_SVR_ERROR);
        }

        if (req.getOpType() == InterOpType.INTER_OP_TYPE_START && handler.isTwoStep()) {
            player.sendPacket(
                    new PacketGadgetInteractRsp(
                            getGadget(), InteractType.INTERACT_TYPE_OPEN_CHEST, InterOpType.INTER_OP_TYPE_START));
            return false;
        } else {
            boolean success;
            if (handler instanceof BossChestInteractHandler bossChestInteractHandler) {
                success =
                        bossChestInteractHandler.onInteract(
                                this,
                                player,
                                req.getResinCostType()
                                                == ResinCostTypeOuterClass.ResinCostType.RESIN_COST_TYPE_CONDENSE
                                        || (req.getResinCostType()
                                                        == ResinCostTypeOuterClass.ResinCostType.RESIN_COST_TYPE_NONE
                                                && req.getIsUseCondenseResin()));
            } else {
                success = handler.onInteract(this, player);
            }
            if (!success) {
                return false;
            }

            getGadget().updateState(ScriptGadgetState.ChestOpened);
            emu.grasscutter.game.player.InvestigationProgress50.recordChest(player,getGadget());
            player.sendPacket(
                    new PacketGadgetInteractRsp(
                            this.getGadget(),
                            InteractTypeOuterClass.InteractType.INTERACT_TYPE_OPEN_CHEST,
                            InterOpType.INTER_OP_TYPE_FINISH));

            return true;
        }
    }

    public void onBuildProto(SceneGadgetInfo.Builder gadgetInfo) {
        if (getGadget().getMetaGadget() == null) {
            return;
        }

        var bossChest = getGadget().getMetaGadget().boss_chest;
        if (bossChest != null) {
            var players = getGadget().getScene().getPlayers().stream().map(Player::getUid).toList();

            gadgetInfo.setBossChest(
                    BossChestInfo.newBuilder()
                            .setMonsterConfigId(bossChest.monster_config_id)
                            .setResin(bossChest.resin)
                            .addAllQualifyUidList(players)
                            .addAllRemainUidList(players)
                            .build());
        }
    }
}
