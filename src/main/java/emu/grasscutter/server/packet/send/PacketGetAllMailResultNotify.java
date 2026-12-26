package emu.grasscutter.server.packet.send;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GetAllMailResultNotifyOuterClass.GetAllMailResultNotify;
import emu.grasscutter.net.proto.MailDataOuterClass.MailData;
import emu.grasscutter.utils.Utils;
import java.time.Instant;
import java.util.*;

public final class PacketGetAllMailResultNotify extends BasePacket {
    /**
     * @param player The player to fetch the mail for.
     * @param gifts Is the mail for gifts?
     */
    public PacketGetAllMailResultNotify(Player player, boolean gifts) {
        super(PacketOpcodes.GetAllMailResultNotify);

        var packet =
                GetAllMailResultNotify.newBuilder()
                        .setTransaction(player.getUid() + "-" + Utils.getCurrentSeconds() + "-" + 0)
                        .setIsCollected(gifts)
                        .setPacketBeSentNum(1)
                        .setPacketNum(1);

        var mails = mailList(player, gifts);
        packet.addAllMailList(mails);
        Grasscutter.getLogger()
                .info("[Mail48] list uid={} collected={} count={}", player.getUid(), gifts, mails.size());

        this.setData(packet.build());
    }

    static List<MailData> mailList(Player player, boolean gifts) {
        long now = Instant.now().getEpochSecond();
        return player.getAllMail().stream()
                .filter(Objects::nonNull)
                .filter(mail -> mail.stateValue == (gifts ? 3 : 1))
                .filter(mail -> mail.expireTime > now)
                .map(mail -> mail.toProto(player))
                .toList();
    }
}
