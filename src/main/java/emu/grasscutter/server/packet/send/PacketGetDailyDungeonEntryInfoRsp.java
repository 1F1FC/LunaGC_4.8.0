package emu.grasscutter.server.packet.send;

import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.dungeon.DungeonEntryData;
import emu.grasscutter.game.player.Player;
import java.util.*;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.*;

public class PacketGetDailyDungeonEntryInfoRsp extends BasePacket {

    public PacketGetDailyDungeonEntryInfoRsp(Integer sceneID) {
        this(null, sceneID);
    }

    public PacketGetDailyDungeonEntryInfoRsp(Player player, int sceneID) {
        super(PacketOpcodes.GetDailyDungeonEntryInfoRsp);

        var resp = GetDailyDungeonEntryInfoRspOuterClass.GetDailyDungeonEntryInfoRsp.newBuilder();

        for (var info :
                GameData.getDungeonEntryDataMap().values().stream()
                        .filter(DungeonEntryData::isShowInAdvHandbook)
                        .filter(d -> sceneID == 0 || d.getSceneId() == sceneID)
                        .sorted(Comparator.comparingInt(DungeonEntryData::getId))
                        .map(d -> getDungeonEntryInfo(player, d))
                        .filter(Objects::nonNull)
                        .toList()) resp.addDailyDungeonInfoList(info);

        this.setData(resp.build());
    }

    private DailyDungeonEntryInfoOuterClass.DailyDungeonEntryInfo getDungeonEntryInfo(
            Player player, DungeonEntryData data) {
        var dungeonEntryId = data.getDungeonEntryId();
        var id = data.getId();

        var point = GameData.getScenePointEntryById(data.getSceneId(), dungeonEntryId);
        if (point == null || point.getPointData() == null) return null;
        point.getPointData().updateDailyDungeon();
        var ids = point.getPointData().getDungeonIds();
        // Trounce entrances use a client roster; the entry table retains its real difficulty IDs.
        if (ids == null || ids.length == 0) ids = data.getCooldownTipsDungeonId();
        if (ids == null || ids.length == 0) return null;
        var candidates = Arrays.stream(ids)
                .mapToObj(dungeon -> GameData.getDungeonDataMap().get(dungeon)).filter(Objects::nonNull).toList();
        if (candidates.isEmpty()) return null;
        var order = Comparator.comparingInt(emu.grasscutter.data.excels.dungeon.DungeonData::getLimitLevel)
                .thenComparingInt(emu.grasscutter.data.excels.dungeon.DungeonData::getId);
        var recommended = candidates.stream().filter(d -> player == null || d.getLimitLevel() <= player.getLevel())
                .max(order).orElseGet(() -> candidates.stream().min(order).orElseThrow());
        var dungeonEntryInfo = DungeonEntryInfoOuterClass.DungeonEntryInfo.newBuilder()
                .setDungeonId(recommended.getId()).build();

        var builder = DailyDungeonEntryInfoOuterClass.DailyDungeonEntryInfo.newBuilder();

        builder.setDungeonEntryId(dungeonEntryId);
        builder.setDungeonEntryConfigId(id);
        builder.setRecommendDungeonId(recommended.getId());
        builder.setRecommendDungeonEntryInfo(dungeonEntryInfo);
        builder.setIsPointUnlocked(player != null && player.getUnlockedScenePoints(data.getSceneId())
                .contains(dungeonEntryId));
        return builder.build();
    }
}
