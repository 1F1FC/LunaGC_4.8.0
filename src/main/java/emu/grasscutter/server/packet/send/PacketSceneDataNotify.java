package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.packet.PacketOpcodes;
import emu.grasscutter.net.proto.SceneDataNotifyOuterClass.SceneDataNotify;
import java.util.Set;

public final class PacketSceneDataNotify extends BasePacket {
    public PacketSceneDataNotify(Player player) {
        super(PacketOpcodes.SceneDataNotify);
        var world = player.getWorld();
        var owner = world != null && world.getHost() != null ? world.getHost() : player;
        // The client replaces its current scene tags here, so send the same owner's tags
        // as world initialization. An empty placeholder would erase active terrain tags.
        this.setData(
                SceneDataNotify.newBuilder()
                        .addAllSceneTagIdList(
                                owner.getSceneTags().getOrDefault(player.getSceneId(), Set.of())));
    }
}
