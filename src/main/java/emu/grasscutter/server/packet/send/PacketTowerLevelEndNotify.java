package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.dungeons.dungeon_results.TowerResult;
import emu.grasscutter.net.packet.*;

public class PacketTowerLevelEndNotify extends BasePacket {
    public PacketTowerLevelEndNotify(TowerResult result) {
        super(PacketOpcodes.TowerLevelEndNotify);
        setData(result.getTowerLevelEndNotify());
    }
}
