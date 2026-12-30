package emu.grasscutter.data.excels;

import com.google.gson.annotations.SerializedName;
import emu.grasscutter.data.*;
import emu.grasscutter.utils.lang.Language;
import it.unimi.dsi.fastutil.ints.*;
import java.util.*;
import lombok.Getter;

@Getter
@ResourceType(name = "DailyTaskExcelConfigData.json")
public class DailyTaskData extends GameResource {
    @SerializedName(
            value = "id",
            alternate = {"ID"})
    private int id;

    private int cityId;
    private int poolId;
    private String type;
    private List<Integer> newGroupVec;
    private String finishType;
    private int finishProgress;
    private int taskRewardId;
    private long titleTextMapHash;
    private long targetTextMapHash;
    private String centerPosition;

    // Different locations can use different text keys for exactly the same visible title.
    // Load only commission titles, once per resource set, independently of the GM handbook cache.
    private static volatile Map<Integer, String> titles = Map.of();

    public String getTitle() {
        int key = (int) titleTextMapHash;
        var title = titles.get(key);
        return title != null ? title : loadTitles(key);
    }

    private static synchronized String loadTitles(int key) {
        if (titles.containsKey(key)) return titles.get(key);
        var keys = new IntOpenHashSet();
        keys.add(key);
        GameData.getDailyTaskDataMap().values().forEach(d -> keys.add((int) d.titleTextMapHash));
        var labels = Language.loadTextMapFile("CHS", keys);
        if (labels.isEmpty()) labels = Language.loadTextMapFile("EN", keys);
        for (int hash : keys) labels.putIfAbsent(hash, "");
        titles = Map.copyOf(labels);
        return titles.get(key);
    }

    @Override
    public int getId() {
        return id;
    }
}
