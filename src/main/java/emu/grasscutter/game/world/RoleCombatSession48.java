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

    private static final int NO_SELECTION = -1;
    private static final int VIGOR = 2;

    // Schedule 4 fight pools 2011-2013. A boss act has just one fixed encounter.
    private static final List<List<Integer>> ACTS =
            List.of(
                    List.of(121, 122, 123, 124, 125),
                    List.of(127, 128, 129, 130, 131),
                    List.of(81),
                    List.of(133, 134, 135, 136, 137),
                    List.of(139, 140, 141, 142, 143),
                    List.of(79),
                    List.of(145, 146, 147, 148, 149),
                    List.of(47));

    public static int actCount(int difficulty) {
        return switch (difficulty) {
            case 5 -> 3;
            case 6 -> 6;
            case 7 -> 8;
            default -> 0;
        };
    }

    private static List<Integer> offer(int act, boolean refreshed) {
        var pool = ACTS.get(act - 1);
        if (pool.size() == 1) return pool;
        return refreshed ? List.of(pool.get(3), pool.get(4), pool.get(0)) : pool.subList(0, 3);
    }

    // Each completed act contributes four avatar IDs. Keep the winning four separate
    // until the player leaves the arena, so replay can discard the result atomically.
    public record Run(
            YearMonth period,
            int difficulty,
            List<Member> opening,
            List<Member> backup,
            boolean refreshed,
            int selectedIndex,
            List<Integer> recruited,
            List<Integer> appearances,
            List<Integer> winningTeam,
            int pickedId) {
        public int act() {
            return 1 + appearances.size() / 4;
        }

        public boolean lastAct() {
            return act() == actCount(difficulty);
        }

        public boolean won() {
            return !winningTeam.isEmpty();
        }

        public List<Integer> levels() {
            return offer(act(), refreshed);
        }

        public int reward() {
            return levels().size() == 1 ? 125 : 80;
        }

        public int flowers() {
            int total = 100;
            for (int i = 0; i < act() - 1; i++) total += ACTS.get(i).size() == 1 ? 125 : 80;
            return total;
        }

        public boolean hasSelection() {
            return selectedIndex != NO_SELECTION;
        }

        public boolean canRefresh() {
            return !refreshed && !hasSelection() && levels().size() > 1;
        }

        public int uses(int id) {
            return Collections.frequency(appearances, id);
        }

        public List<Member> cast() {
            var members = new ArrayList<>(opening);
            for (var member : backup) if (recruited.contains(member.avatarId())) members.add(member);
            return List.copyOf(members);
        }

        public List<Member> reserves() {
            return backup.stream().filter(m -> !recruited.contains(m.avatarId())).toList();
        }

        public List<Member> candidates() {
            if (!won() || lastAct()) return List.of();
            return reserves().stream().limit(2).toList();
        }

        public Member playable(int id) {
            if (uses(id) >= VIGOR) return null;
            return cast().stream().filter(m -> m.avatarId() == id).findFirst().orElse(null);
        }

        private Run event(boolean reroll, int index) {
            return new Run(
                    period, difficulty, opening, backup, reroll, index, recruited, appearances, List.of(), 0);
        }

        private Run result(List<Integer> team, int pick) {
            return new Run(
                    period,
                    difficulty,
                    opening,
                    backup,
                    refreshed,
                    selectedIndex,
                    recruited,
                    appearances,
                    team,
                    pick);
        }

        private Run advance() {
            var joined = new ArrayList<>(recruited);
            var used = new ArrayList<>(appearances);
            used.addAll(winningTeam);
            var offers = candidates();
            // A timeout or direct dungeon exit can bypass the selection packet.
            if (!offers.isEmpty()) joined.add(pickedId == 0 ? offers.get(0).avatarId() : pickedId);
            // Only fight cards are available on this server. Fill a short party from
            // reserves if two-use actors retire and no recruitment card can be drawn.
            long ready =
                    cast().stream().filter(m -> Collections.frequency(used, m.avatarId()) < VIGOR).count();
            ready += joined.size() - recruited.size();
            for (var reserve : reserves()) {
                if (ready >= 4) break;
                if (!joined.contains(reserve.avatarId())) {
                    joined.add(reserve.avatarId());
                    ready++;
                }
            }
            return new Run(
                    period,
                    difficulty,
                    opening,
                    backup,
                    false,
                    NO_SELECTION,
                    List.copyOf(joined),
                    List.copyOf(used),
                    List.of(),
                    0);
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
        // Absent on v128 and older saves.
        private List<Integer> recruited = new ArrayList<>();
        private List<Integer> appearances = new ArrayList<>();
        private List<Integer> winningTeam = new ArrayList<>();
        private int pickedId;

        public SavedRun() {}

        private SavedRun(Run run) {
            period = run.period().toString();
            difficulty = run.difficulty();
            opening = new ArrayList<>(run.opening().stream().map(Member::selectionId).toList());
            backup = new ArrayList<>(run.backup().stream().map(Member::avatarId).toList());
            refreshed = run.refreshed();
            selectedIndex = run.selectedIndex();
            enteredStage = run.hasSelection();
            recruited = new ArrayList<>(run.recruited());
            appearances = new ArrayList<>(run.appearances());
            winningTeam = new ArrayList<>(run.winningTeam());
            pickedId = run.pickedId();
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
                    && recruited != null
                    && new HashSet<>(recruited).size() == recruited.size()
                    && backup.containsAll(recruited)
                    && appearances != null
                    && !appearances.contains(null)
                    && appearances.size() % 4 == 0
                    && appearances.size() < 4 * actCount(difficulty)
                    && selectedIndex < offer(1 + appearances.size() / 4, refreshed).size()
                    && winningTeam != null
                    && !winningTeam.contains(null)
                    && (winningTeam.isEmpty()
                            ? pickedId == 0
                            : enteredStage
                                    && selectedIndex >= 0
                                    && winningTeam.size() == 4
                                    && new HashSet<>(winningTeam).size() == 4);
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
                        saved == null ? NO_SELECTION : saved.selectedIndex,
                        saved == null ? List.of() : List.copyOf(saved.recruited),
                        saved == null ? List.of() : List.copyOf(saved.appearances),
                        saved == null ? List.of() : List.copyOf(saved.winningTeam),
                        saved == null ? 0 : saved.pickedId);
        if (saved == null) publish(player, run);
        else {
            var castIds = run.cast().stream().map(Member::avatarId).toList();
            if (!castIds.containsAll(run.appearances())
                    || castIds.stream().anyMatch(id -> run.uses(id) > VIGOR)
                    || run.winningTeam().stream().anyMatch(id -> run.playable(id) == null)
                    || (run.pickedId() != 0
                            && run.candidates().stream().noneMatch(m -> m.avatarId() == run.pickedId())))
                return SCHEDULE_NOT_MET;
            active = run;
            // A validated v129 save may already contain cleared acts but no reward history.
            player
                    .getPlayerProgress()
                    .getRoleCombatRewards()
                    .recordClear(period, run.won() ? run.act() : run.act() - 1);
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
        endRun(player);
        return difficulty;
    }

    private void endRun(Player player) {
        active = null;
        player.getPlayerProgress().setRoleCombatRun(null);
        trialMirrors = Map.of();
        // Keep publishedMirrors until the empty run notification removes those GUIDs.
    }

    public synchronized int refresh(Player player, YearMonth period, boolean reroll) {
        var run = current(period);
        if (run == null) return SCHEDULE_NOT_MET;
        if (reroll) {
            if (!run.canRefresh()) return 1619;
            publish(player, run.event(true, NO_SELECTION));
        }
        return 0;
    }

    public synchronized Run win(Player player, YearMonth period, List<Long> guids) {
        var run = current(period);
        if (run == null
                || !run.hasSelection()
                || run.won()
                || guids.size() != 4
                || player.getSceneId() != RoleCombatRoom48.stage(run.difficulty())) return null;
        var ids = new ArrayList<Integer>();
        for (long guid : guids) {
            var member = run.cast().stream().filter(m -> m.guid() == guid).findFirst().orElse(null);
            if (member == null || ids.contains(member.avatarId()) || run.uses(member.avatarId()) >= VIGOR)
                return null;
            ids.add(member.avatarId());
        }
        publish(player, run.result(List.copyOf(ids), 0));
        player.getPlayerProgress().getRoleCombatRewards().recordClear(period, run.act());
        return active;
    }

    public synchronized long selectAvatar(Player player, YearMonth period, int index) {
        var run = current(period);
        if (run == null
                || !run.won()
                || player.getSceneId() != RoleCombatRoom48.stage(run.difficulty())
                || index < 0
                || index >= run.candidates().size()) return 0;
        var member = run.candidates().get(index);
        if (run.pickedId() != 0) return run.pickedId() == member.avatarId() ? member.guid() : 0;
        publish(player, run.result(run.winningTeam(), member.avatarId()));
        return member.guid();
    }

    synchronized void discardVictory(Player player, Run attempt) {
        if (active == attempt && attempt.won())
            publish(player, attempt.event(attempt.refreshed(), attempt.selectedIndex()));
    }

    public synchronized boolean returnToEvents(Player player, YearMonth period) {
        var run = current(period);
        if (run == null || !run.hasSelection() || RoleCombatRoom48.isStage(player.getSceneId()))
            return false;
        if (!run.won()) {
            publish(player, run.event(run.refreshed(), NO_SELECTION));
        } else if (run.lastAct()) {
            endRun(player);
        } else {
            publish(player, run.advance());
        }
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
            run = run.event(run.refreshed(), index);
        }
        publish(player, run);
        return 0;
    }
}
