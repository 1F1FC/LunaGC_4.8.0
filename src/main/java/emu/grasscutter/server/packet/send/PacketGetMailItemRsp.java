package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.inventory.RewardGrant;
import emu.grasscutter.game.mail.Mail;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.ActionReason;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.EquipParamOuterClass;
import emu.grasscutter.net.proto.GetMailItemRspOuterClass.GetMailItemRsp;
import java.util.*;
import java.util.stream.Collectors;

public class PacketGetMailItemRsp extends BasePacket {

    public PacketGetMailItemRsp(Player player, List<Integer> mailList) {
        super(PacketOpcodes.GetMailItemRsp);
        List<Mail> claimedMessages = new ArrayList<>();
        List<EquipParamOuterClass.EquipParam> claimedItems = new ArrayList<>();

        GetMailItemRsp.Builder proto = GetMailItemRsp.newBuilder();

        synchronized (player) {
            var rewards = new ArrayList<GameItem>();
            for (int mailId : new LinkedHashSet<>(mailList)) {
                Mail message = player.getMail(mailId);
                if (message == null
                        || message.isAttachmentGot
                        || message.expireTime <= System.currentTimeMillis() / 1000L
                        || message.itemList == null
                        || message.itemList.isEmpty()) continue;
                var items = new ArrayList<GameItem>();
                boolean valid = true;
                for (var attachment : message.itemList) {
                    int first = items.size();
                    if (attachment == null || attachment.itemLevel < 0
                            || !RewardGrant.append(
                                    items, attachment.itemId, attachment.itemCount)) {
                        valid = false;
                        break;
                    }
                    for (int i = first; i < items.size(); i++) {
                        var item = items.get(i);
                        item.setLevel(Math.max(1, attachment.itemLevel));
                        item.setPromoteLevel(GameItem.getMinPromoteLevel(item.getLevel()));
                    }
                }
                if (!valid) continue;
                rewards.addAll(items);
                claimedMessages.add(message);
            }
            // Snapshot the attachment counts before equal material stacks are merged.
            for (var item : rewards) {
                claimedItems.add(EquipParamOuterClass.EquipParam.newBuilder()
                        .setItemId(item.getItemId())
                        .setItemNum(item.getCount())
                        .setItemLevel(item.getLevel())
                        .setPromoteLevel(item.getPromoteLevel())
                        .build());
            }
            if (rewards.isEmpty()) {
                proto.setRetcode(emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_FAIL_VALUE);
            } else if (!RewardGrant.tryGrant(player.getInventory(), rewards, ActionReason.MailAttachment)) {
                proto.setRetcode(
                        emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_ITEM_EXCEED_LIMIT_VALUE);
                claimedMessages.clear();
                claimedItems.clear();
            } else {
                for (var message : claimedMessages) {
                    message.isAttachmentGot = true;
                    player.replaceMailByIndex(player.getMailId(message), message);
                }
                if (!claimedMessages.isEmpty()) player.save();
            }
        }

        proto.addAllMailIdList(
                claimedMessages.stream().map(player::getMailId).collect(Collectors.toList()));
        proto.addAllItemList(claimedItems);

        this.setData(proto.build());
        player.sendPacket(
                new PacketMailChangeNotify(
                        player, claimedMessages)); // For some reason you have to also send the MailChangeNotify
        // packet
    }
}
