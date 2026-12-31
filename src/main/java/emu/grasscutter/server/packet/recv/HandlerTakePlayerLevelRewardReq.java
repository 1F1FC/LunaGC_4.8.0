package emu.grasscutter.server.packet.recv;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.inventory.*;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.TakePlayerLevelRewardReqOuterClass.TakePlayerLevelRewardReq;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketTakePlayerLevelRewardRsp;
import emu.grasscutter.server.packet.send.PacketPlayerLevelRewardUpdateNotify;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import java.util.*;

@Opcodes(PacketOpcodes.TakePlayerLevelRewardReq)
public class HandlerTakePlayerLevelRewardReq extends PacketHandler {
    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        Player pl = session.getPlayer();
        synchronized (pl) {
            TakePlayerLevelRewardReq req = TakePlayerLevelRewardReq.parseFrom(payload);
            int level = req.getLevel();
            Set<Integer> rewardedLevels = session.getPlayer().getRewardedLevels();
            var levelData = GameData.getPlayerLevelDataMap().get(level);
            if (level <= 0 || level > pl.getLevel() || levelData == null || rewardedLevels.contains(level)) {
                session.send(new PacketTakePlayerLevelRewardRsp(level, 0, Retcode.RET_FAIL));
                return;
            }
            int rewardId = levelData.getRewardId();
            var items = RewardGrant.resolve(rewardId);
            if (items == null) {
                session.send(new PacketTakePlayerLevelRewardRsp(level, 0, Retcode.RET_SVR_ERROR));
                return;
            }
            synchronized (pl.getInventory()) {
                if (!InventoryCapacity50.canReceive(pl.getInventory(), items)) {
                    session.send(new PacketTakePlayerLevelRewardRsp(level, 0, Retcode.RET_ITEM_EXCEED_LIMIT));
                    return;
                }
                pl.getInventory().addItems(items, ActionReason.PlayerUpgradeReward);
            }
            rewardedLevels.add(level);
            pl.save();
            session.send(new PacketPlayerLevelRewardUpdateNotify(rewardedLevels));
            session.send(new PacketTakePlayerLevelRewardRsp(level, rewardId));
        }
    }
}
