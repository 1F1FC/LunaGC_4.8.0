package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.tower.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.TowerBriefDataNotifyOuterClass.TowerBriefDataNotify;
import emu.grasscutter.utils.helpers.DateHelper;

public class PacketTowerBriefDataNotify extends BasePacket {
    public PacketTowerBriefDataNotify(TowerSystem system, TowerManager manager) {
        super(PacketOpcodes.TowerBriefDataNotify);
        var config = system.getTowerScheduleConfig();
        var records = manager.getRecordMap();
        int stars =
                system.getScheduleFloors().stream()
                        .filter(records::containsKey)
                        .mapToInt(id -> records.get(id).getStarCount())
                        .sum();
        setData(
                TowerBriefDataNotify.newBuilder()
                        .setTowerScheduleId(system.getCurrentTowerScheduleData().getScheduleId())
                        .setScheduleStartTime(DateHelper.getUnixTime(config.getScheduleStartTime()))
                        .setNextScheduleChangeTime(DateHelper.getUnixTime(config.getNextScheduleChangeTime()))
                        .setIsFinishedEntranceFloor(manager.canEnterScheduleFloor())
                        .setTotalStarNum(stars));
    }
}
