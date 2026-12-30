package emu.grasscutter.game.world;

import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.ElementType;
import java.time.YearMonth;
import java.util.*;

/** A theatre selection belongs to the login that allocated the preview GUIDs. */
public final class RoleCombatSession48 {
    private static final Set<Integer> GUESTS = Set.of(10000073, 10000038, 10000091, 10000096);
    private static final Set<ElementType> ELEMENTS =
            Set.of(ElementType.Water, ElementType.Ice, ElementType.Wind);
    public static final int RENT_NOT_FOUND = 1623;
    public static final int SCHEDULE_NOT_MET = 1606;

    public record Member(int avatarId, long guid, int costume, boolean trial) {}

    public record Choice(int id, boolean trial, boolean opening) {}

    public record Run(
            YearMonth period,
            int difficulty,
            List<Member> opening,
            List<Member> backup,
            boolean refreshed) {}

    private Map<Integer, Member> previews = Map.of();
    private Run active;

    public synchronized void setPreviews(Map<Integer, Member> trials) {
        previews = Map.copyOf(trials);
    }

    public synchronized Run current(YearMonth period) {
        if (active != null && !active.period().equals(period)) active = null;
        return active;
    }

    public synchronized int start(
            Player player, YearMonth period, int difficulty, List<Choice> choices) {
        // Schedule 4 uses difficulties 5/6/7 and six opening roles, including owned alternatives.
        int reserves =
                switch (difficulty) {
                    case 5 -> 4;
                    case 6 -> 8;
                    case 7 -> 12;
                    default -> -1;
                };
        if (reserves < 0) return SCHEDULE_NOT_MET;
        if (choices.size() != 6 + reserves || previews.size() != 6) return -1;

        var opening = new ArrayList<Member>();
        var backup = new ArrayList<Member>();
        var ids = new HashSet<Integer>();
        for (var choice : choices) {
            Member member;
            if (choice.trial()) {
                member = previews.get(choice.id());
                if (member == null || !choice.opening()) return -1;
            } else {
                var owned = player.getAvatars().getAvatarById(choice.id());
                if (owned == null || owned.getGuid() == 0) return -1;
                if (owned.getLevel() < (difficulty == 7 ? 70 : 60)) return 1604;
                boolean isOpening = previews.values().stream().anyMatch(m -> m.avatarId() == choice.id());
                if (isOpening != choice.opening()) return -1;
                if (!isOpening
                        && !GUESTS.contains(choice.id())
                        && (owned.getSkillDepot() == null
                                || !ELEMENTS.contains(owned.getSkillDepot().getElementType()))) return -1;
                member = new Member(owned.getAvatarId(), owned.getGuid(), owned.getCostume(), false);
            }
            if (member.guid() == 0 || !ids.add(member.avatarId())) return -1;
            (choice.opening() ? opening : backup).add(member);
        }
        if (opening.size() != 6 || backup.size() != reserves) return -1;
        var previous = current(period);
        if (previous != null
                && previous.difficulty() == difficulty
                && previous.opening().equals(opening)
                && previous.backup().equals(backup)) return 0;
        active = new Run(period, difficulty, List.copyOf(opening), List.copyOf(backup), false);
        return 0;
    }

    public synchronized int refresh(YearMonth period, boolean reroll) {
        var run = current(period);
        if (run == null) return SCHEDULE_NOT_MET;
        if (reroll) {
            if (run.refreshed()) return 1619;
            active = new Run(period, run.difficulty(), run.opening(), run.backup(), true);
        }
        return 0;
    }
}
