package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.HomeResourceNotifyOuterClass;
import emu.grasscutter.net.proto.HomeResourceOuterClass.HomeResource;

public class PacketHomeResourceNotify extends BasePacket {
    public PacketHomeResourceNotify(Player player) {
        super(PacketOpcodes.HomeResourceNotify);

        this.setData(HomeResourceNotifyOuterClass.HomeResourceNotify.newBuilder()
                .setFetterExp(snapshot(player, false)).setHomeCoin(snapshot(player, true)));
    }

    static HomeResource snapshot(Player player, boolean coin) {
        var home = player.getHome();
        if (home == null) return HomeResource.getDefaultInstance();
        synchronized (home) {
            return HomeResource.newBuilder()
                    .setNextRefreshTime(home.getNextUpdateTime())
                    .setStoreLimit(coin ? home.getMaxCoin(home.getLevel()) : home.getMaxFetter(home.getLevel()))
                    .setStoreValue(coin ? home.getStoredCoin() : home.getStoredFetterExp())
                    .build();
        }
    }
}
