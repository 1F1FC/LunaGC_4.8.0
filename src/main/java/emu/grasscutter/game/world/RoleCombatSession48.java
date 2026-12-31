package emu.grasscutter.game.world;

import com.google.protobuf.ByteString;
import dev.morphia.annotations.Entity;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.ElementType;
import java.time.YearMonth;
import java.util.*;

/** Rebuild the saved theatre lineup with the GUIDs allocated by the current login. */
public final class RoleCombatSession48 {
    // Keep the schedule 4 guests from the resource pack and the additional invitations
    // offered by the installed 4.8 client (Emilie, Dehya and Xiangling).
    private static final Set<Integer> GUESTS =
            Set.of(10000073, 10000038, 10000091, 10000096, 10000099, 10000079, 10000023);
    private static final Set<ElementType> ELEMENTS =
            Set.of(ElementType.Water, ElementType.Ice, ElementType.Wind);
    public static final int RENT_NOT_FOUND = 1623;
    public static final int SCHEDULE_NOT_MET = 1606;

    public record Member(
            int avatarId,
            long guid,
            int costume,
            int trialId,
            ByteString mirrorInfo,
            Avatar trialAvatar) {
        public boolean trial() {
            return trialId != 0;
        }

        private int selectionId() {
            return trial() ? trialId : avatarId;
        }
    }

    public record Choice(int id, boolean trial, boolean opening) {}

    // Opening encounters from the 4.8 RoleCombatLevel table (tag 21).
    private static final List<Integer> OPENING_LEVELS = List.of(121, 122, 123);
    private static final List<Integer> REFRESHED_LEVELS = List.of(124, 125, 121);
    private static final int NO_SELECTION = -1;

    public record Run(
            YearMonth period,
            int difficulty,
            List<Member> opening,
            List<Member> backup,
            boolean refreshed,
            int selectedIndex) {
        public List<Integer> levels() {
            return refreshed ? REFRESHED_LEVELS : OPENING_LEVELS;
        }

        public boolean hasSelection() {
            return selectedIndex != NO_SELECTION;
        }

        public boolean canRefresh() {
            return !refreshed && !hasSelection();
        }
    }

    /** Stored inside PlayerProgress. Trial config IDs and owned avatar IDs have distinct ranges. */
    @Entity
    public static class SavedRun {
        private String period;
        private int difficulty;
        private List<Integer> opening;
        private List<Integer> backup;
        private boolean refreshed;
        private int selectedIndex = NO_SELECTION;
        // Missing in v121, where confirmation never moved the player out of the lounge.
        private boolean enteredStage;

        public SavedRun() {}

        private SavedRun(Run run) {
            period = run.period().toString();
            difficulty = run.difficulty();
            opening = new ArrayList<>(run.opening().stream().map(Member::selectionId).toList());
            backup = new ArrayList<>(run.backup().stream().map(Member::avatarId).toList());
            refreshed = run.refreshed();
            selectedIndex = run.selectedIndex();
            enteredStage = run.hasSelection();
        }

        public boolean matches(YearMonth month) {
            int reserves = reserveCount(difficulty);
            return month.toString().equals(period)
                    && reserves > 0
                    && opening != null
                    && opening.size() == 6
                    && !opening.contains(null)
                    && backup != null
                    && backup.size() == reserves
                    && !backup.contains(null)
                    && selectedIndex >= NO_SELECTION
                    && selectedIndex < (refreshed ? REFRESHED_LEVELS : OPENING_LEVELS).size();
        }
    }

    private Map<Integer, Member> trialMirrors = Map.of();
    private List<Long> publishedMirrors = List.of();
    private Run active;

    public synchronized void setTrialMirrors(Map<Integer, Member> trials) {
        // Reopening selection may replace its own previews, never the live run's GUIDs.
        if (trialMirrors.isEmpty()) trialMirrors = Map.copyOf(trials);
    }

    public synchronized boolean hasTrialMirrors() {
        return !trialMirrors.isEmpty();
    }

    public synchronized List<Long> replacePublishedMirrors(List<Long> guids) {
        var previous = publishedMirrors;
        publishedMirrors = List.copyOf(guids);
        return previous;
    }

    public synchronized Run current(YearMonth period) {
        if (active != null && !active.period().equals(period)) active = null;
        return active;
    }

    private void publish(Player player, Run run) {
        // Normal player saves (including logout and orderly shutdown) persist this snapshot.
        player.getPlayerProgress().setRoleCombatRun(new SavedRun(run));
        active = run;
    }

    public synchronized int restore(Player player, YearMonth month, SavedRun saved) {
        if (current(month) != null) return 0;
        if (!saved.matches(month)) return SCHEDULE_NOT_MET;
        var choices = new ArrayList<Choice>();
        for (int id : saved.opening) choices.add(new Choice(id, trialMirrors.containsKey(id), true));
        for (int id : saved.backup) choices.add(new Choice(id, false, false));
        return start(player, month, saved.difficulty, choices, saved);
    }

    public static int reserveCount(int difficulty) {
        return switch (difficulty) {
            case 5 -> 4;
            case 6 -> 8;
            case 7 -> 12;
            default -> -1;
        };
    }

    private static int reject(String reason) {
        Grasscutter.getLogger().info("[RoleCombat] Start rejected: {}", reason);
        return -1;
    }

    public synchronized int start(
            Player player, YearMonth period, int difficulty, List<Choice> choices) {
        return start(player, period, difficulty, choices, null);
    }

    private int start(
            Player player, YearMonth period, int difficulty, List<Choice> choices, SavedRun saved) {
        int reserves = reserveCount(difficulty);
        if (reserves < 0) return SCHEDULE_NOT_MET;
        if (choices.size() != 6 + reserves) return reject("roster size");
        if (trialMirrors.size() != 6) return reject("incomplete trials");

        var opening = new ArrayList<Member>();
        var backup = new ArrayList<Member>();
        var ids = new HashSet<Integer>();
        for (var choice : choices) {
            Member member;
            if (choice.trial()) {
                member = trialMirrors.get(choice.id());
                if (member == null || !choice.opening()) return reject("invalid opening trial");
            } else {
                var owned = player.getAvatars().getAvatarById(choice.id());
                if (owned == null || owned.getGuid() == 0) return reject("owned avatar unavailable");
                if (owned.getLevel() < (difficulty == 7 ? 70 : 60)) return 1604;
                boolean isOpening =
                        trialMirrors.values().stream().anyMatch(m -> m.avatarId() == choice.id());
                if (isOpening != choice.opening()) return reject("opening slot mismatch");
                if (!isOpening
                        && !GUESTS.contains(choice.id())
                        && (owned.getSkillDepot() == null
                                || !ELEMENTS.contains(owned.getSkillDepot().getElementType())))
                    return reject("ineligible reserve");
                member =
                        new Member(
                                owned.getAvatarId(),
                                owned.getGuid(),
                                owned.getCostume(),
                                0,
                                ByteString.EMPTY,
                                null);
            }
            if (member.guid() == 0 || !ids.add(member.avatarId()))
                return reject("duplicate or invalid member");
            (choice.opening() ? opening : backup).add(member);
        }
        if (opening.size() != 6 || backup.size() != reserves) return reject("opening or reserve count");
        var previous = current(period);
        if (previous != null
                && previous.difficulty() == difficulty
                && previous.opening().equals(opening)
                && previous.backup().equals(backup)) return 0;
        var run =
                new Run(
                        period,
                        difficulty,
                        List.copyOf(opening),
                        List.copyOf(backup),
                        saved != null && saved.refreshed,
                        saved == null ? NO_SELECTION : saved.selectedIndex);
        if (saved == null) publish(player, run);
        else {
            active = run;
            // v122-v124 kept enteredStage after exiting. A v121 confirmation without
            // that marker is still pending and must be handled after the room handshake.
            if (saved.enteredStage && !RoleCombatRoom48.isStage(player.getSceneId())) {
                returnToEvents(player, period);
            }
        }
        return 0;
    }

    /** Returns the ended difficulty. A refused room transfer leaves both copies intact. */
    public synchronized int surrender(Player player, YearMonth period) {
        var run = current(period);
        var progress = player.getPlayerProgress();
        var saved = progress.getRoleCombatRun();
        if (run == null && (saved == null || !saved.matches(period))) return 0;
        int difficulty = run != null ? run.difficulty() : saved.difficulty;
        if (!RoleCombatRoom48.returnAfterSurrender(player)) return 0;
        active = null;
        progress.setRoleCombatRun(null);
        trialMirrors = Map.of();
        // Keep publishedMirrors until the empty run notification removes those GUIDs.
        return difficulty;
    }

    public synchronized int refresh(Player player, YearMonth period, boolean reroll) {
        var run = current(period);
        if (run == null) return SCHEDULE_NOT_MET;
        if (reroll) {
            if (!run.canRefresh()) return 1619;
            publish(
                    player,
                    new Run(period, run.difficulty(), run.opening(), run.backup(), true, NO_SELECTION));
        }
        return 0;
    }

    public synchronized boolean returnToEvents(Player player, YearMonth period) {
        var run = current(period);
        if (run == null || !run.hasSelection() || RoleCombatRoom48.isStage(player.getSceneId()))
            return false;
        // Leaving an unstarted fight cancels that choice, not the cast or the reroll.
        publish(
                player,
                new Run(
                        period, run.difficulty(), run.opening(), run.backup(), run.refreshed(), NO_SELECTION));
        return true;
    }

    public synchronized boolean resumePendingStage(Player player, YearMonth period) {
        var run = current(period);
        var saved = player.getPlayerProgress().getRoleCombatRun();
        if (player.getSceneId() != RoleCombatRoom48.SCENE
                || run == null
                || !run.hasSelection()
                || saved == null
                || saved.enteredStage) return false;
        return selectEvent(player, period, run.selectedIndex()) == 0;
    }

    public synchronized int selectEvent(Player player, YearMonth period, int index) {
        var run = current(period);
        if (run == null) return SCHEDULE_NOT_MET;
        if (index < 0 || index >= run.levels().size()) return -1;
        if (run.hasSelection() && run.selectedIndex() != index) return -1;
        // The scene changes synchronously. A retransmission in the arena must not
        // start another scene handshake, even if the original response was lost.
        if (RoleCombatRoom48.isStage(player.getSceneId())) {
            return run.hasSelection() && player.getSceneId() == RoleCombatRoom48.stage(run.difficulty())
                    ? 0
                    : SCHEDULE_NOT_MET;
        }
        // A saved choice (including v121) can be resumed from the lounge.
        // Only commit a new choice once the world actually accepts the transfer.
        if (!RoleCombatRoom48.enterStage(player, run.difficulty())) return -1;
        if (!run.hasSelection()) {
            run = new Run(period, run.difficulty(), run.opening(), run.backup(), run.refreshed(), index);
        }
        publish(player, run);
        return 0;
    }
}
