package emu.grasscutter.game.quest;

import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.quest.QuestData;
import emu.grasscutter.net.proto.ChapterStateOuterClass.ChapterState;
import emu.grasscutter.server.packet.send.PacketChapterStateNotify;
import emu.grasscutter.server.packet.send.QuestProgressPackets;
import emu.grasscutter.utils.Utils;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** GM progress edits. Ordinary single-quest completion still runs GameQuest.finish(). */
public enum QuestBatch {
    CURRENT, ALL, SUMMER;

    public record Result(int parents, int children) {}

    Set<Integer> targets(QuestManager manager) {
        return switch (this) {
            // Match /quest list at command time, then finish the whole accepted chain.
            case CURRENT -> manager.getActiveMainQuests().stream()
                    .filter(main -> !main.getActiveQuests().isEmpty())
                    .map(GameMainQuest::getParentQuestId).collect(Collectors.toSet());
            case ALL -> Set.copyOf(GameData.getMainQuestDataMap().keySet());
            case SUMMER -> Set.of(40162, 40163, 40164, 40165);
        };
    }

    static Result finish(QuestManager manager, Set<Integer> targets, Consumer<List<GameMainQuest>> save) {
        if (targets.isEmpty()) return new Result(0, 0);
        var rows = GameData.getQuestDataMap().values().stream()
                .filter(data -> targets.contains(data.getMainId()))
                .collect(Collectors.groupingBy(QuestData::getMainId));
        var player = manager.getPlayer();
        var changed = new ArrayList<GameMainQuest>();
        var chapters = new TreeSet<Integer>();
        int children = 0;
        synchronized (manager) {
            int now = Utils.getCurrentSeconds();
            for (int id : new TreeSet<>(targets)) {
                var config = GameData.getMainQuestDataMap().get(id);
                if (config == null) throw new IllegalStateException("Missing parent quest " + id);
                var prior = manager.getMainQuestById(id);
                var steps = rows.getOrDefault(id, List.of());
                var main = new GameMainQuest(player, id);
                int count = main.markFinished(prior, steps, now);
                if (prior != null && prior.isFinished() && !prior.isActive() && count == 0) continue;
                changed.add(main);
                children += count;
                // Close the chapters the client has open, without starting any new chapters.
                if (prior != null && prior.isActive() && config.getChapterId() > 0)
                    chapters.add(config.getChapterId());
            }
            if (changed.isEmpty()) return new Result(0, 0);
            save.accept(changed);
            manager.publishFinished(changed);
        }
        QuestProgressPackets.finished(player, changed);
        for (int chapter : chapters)
            player.sendPacket(new PacketChapterStateNotify(chapter, ChapterState.CHAPTER_STATE_END));
        return new Result(changed.size(), children);
    }
}
