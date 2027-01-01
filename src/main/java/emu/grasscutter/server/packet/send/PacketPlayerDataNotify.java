package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.PlayerDataNotifyOuterClass.PlayerDataNotify;
import emu.grasscutter.net.proto.PropValueOuterClass.PropValue;
import java.time.LocalDate;

public class PacketPlayerDataNotify extends BasePacket {

    public PacketPlayerDataNotify(Player player) {
        this(player, player.isDailyResetDue(LocalDate.now()));
    }

    public PacketPlayerDataNotify(Player player, boolean firstLoginToday) {
        super(PacketOpcodes.PlayerDataNotify, 2);

        PlayerDataNotify.Builder p =
                PlayerDataNotify.newBuilder()
                        .setNickName(player.getNickname())
                        .setServerTime(System.currentTimeMillis())
                        .setIsFirstLoginToday(firstLoginToday)
                        .setRegionId(player.getRegionId());

        player
                .getProperties()
                .forEach(
                        (key, value) -> {
                            p.putPropMap(
                                    key, PropValue.newBuilder().setType(key).setIval(value).setVal(value).build());
                        });

        this.setData(p.build());
    }
}
