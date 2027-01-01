package emu.grasscutter.net.proto48;

import com.google.protobuf.ByteString;
import com.google.protobuf.CodedInputStream;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.world.RoleCombatBattle48;
import emu.grasscutter.game.world.RoleCombatRewards48;
import emu.grasscutter.game.world.RoleCombatRoom48;
import emu.grasscutter.game.world.RoleCombatSession48;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.server.packet.send.PacketAvatarDelNotify;
import java.io.IOException;
import java.time.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** RoleCombat has its own schedule and native messages, separate from NewActivity. */
public final class ActivityEntryMessages48 {
    private ActivityEntryMessages48() {}

    private static final int SCHEDULE = 4;
    private static final int QUEST_NOT_MET = 1620;
    private static final ZoneOffset SERVER_OFFSET = ZoneOffset.ofHours(8);
    // RoleCombatSchedule 4 -> avatarConfigId 2 -> TrialAvatarExcelConfigData.
    private static final List<Integer> TRIALS = List.of(6074, 6009, 6006, 6008, 6000, 6059);

    public static int opcode(String name) {
        return switch (name) {
            case "RoleCombatTakeRewardReq" -> 23195;
            case "RoleCombatTakeRewardRsp" -> 20853;
            case "RoleCombatTakeOneoffRewardReq" -> 730;
            case "RoleCombatTakeOneoffRewardRsp" -> 25526;
            case "RoleCombatSurrenderReq" -> 8895;
            case "RoleCombatSurrenderRsp" -> 3116;
            case "CharMasterInfoNotify" -> 859;
            case "RoleCombatEnterRestRoomReq" -> 6994;
            case "RoleCombatGetInfoReq" -> 23928;
            case "RoleCombatGetTrialAvatarReq" -> 20463;
            case "RoleCombatGetFortuneReq" -> 7338;
            case "RoleCombatSetParamReq" -> 24662;
            case "RoleCombatGetRecordReq" -> 9156;
            case "RoleCombatGetFriendListReq" -> 27282;
            case "RoleCombatRefreshFriendListReq" -> 24903;
            case "RoleCombatGetFriendRentAvatarReq" -> 66;
            case "RoleCombatStartReq" -> 25653;
            case "RoleCombatRefreshEventReq" -> 24024;
            case "RoleCombatSelectEventReq" -> 21134;
            case "RoleCombatSelectAvatarReq" -> 27994;
            case "RoleCombatSelectAvatarRsp" -> 21615;
            case "RoleCombatChangeTeamReq" -> 5243;
            case "RoleCombatChangeTeamRsp" -> 27291;
            case "RoleCombatStartGalleryReq" -> 23525;
            case "RoleCombatStartGalleryRsp" -> 27938;
            case "RoleCombatResetStageReq" -> 5270;
            case "RoleCombatAgainReq" -> 20780;
            case "RoleCombatStageSettleNotify" -> 1764;
            case "CurrentGalleryInfoNotify" -> 2993; // APFHKMNEGCO
            case "CurrentGalleryScoreBoardNotify" -> 20458; // KLGMLEEMDCB
            case "FairyTalesCurrentSettleNotify" -> 7492; // MDKNOENPGIA
            case "EnterOceanCurrentNotify" -> 1808; // KEPDBNBBODH
            case "InterruptGalleryReq" -> 28126; // GPMIBGCBGMP
            case "PhotoActivityClientViewReq" -> 21751; // PPDHEIPECPD
            case "PhotoActivityClientViewRsp" -> 26089; // NOAENGJJGGP
            case "RoleCombatGalleryStartNotify" -> 29611;
            case "RoleCombatGalleryStopNotify" -> 988;
            case "RoleCombatGetFriendRentAvatarRsp" -> 22757;
            case "RoleCombatStartRsp" -> 503;
            case "MirrorAvatarDataNotify" -> 920;
            case "RoleCombatRunNotify" -> 5954;
            case "RoleCombatRefreshEventRsp" -> 4990;
            case "RoleCombatSelectEventRsp" -> 2904;
            case "RoleCombatGetInfoRsp" -> 1892;
            case "RoleCombatDataNotify" -> 8638;
            case "RoleCombatGetTrialAvatarRsp" -> 26658;
            case "RoleCombatGetFortuneRsp" -> 25403;
            case "RoleCombatSetParamRsp" -> 7215;
            case "RoleCombatGetRecordRsp" -> 8627;
            case "RoleCombatGetFriendListRsp" -> 1880;
            default -> 0;
        };
    }

    public static final class TheatrePacket extends BasePacket {
        private TheatrePacket(String name, UnknownFieldSet.Builder data) {
            super(opcode(name));
            setData(data.build().toByteArray());
        }
    }

    private static UnknownFieldSet.Field number(long value) {
        return UnknownFieldSet.Field.newBuilder().addVarint(value).build();
    }

    private static UnknownFieldSet.Field schedule(Player player, Instant now) {
        // Replay the last 4.8 schedule in a live monthly window. A reset occurs at 04:00 UTC+8.
        var day = now.atOffset(SERVER_OFFSET).minusHours(4).toLocalDate();
        var start = day.withDayOfMonth(1).atTime(4, 0).atOffset(SERVER_OFFSET);
        var progress = player.getPlayerProgress();
        int bgm = progress.getRoleCombatBgm();
        var info =
                UnknownFieldSet.newBuilder()
                        .addField(3, number(SCHEDULE))
                        .addField(1235, number(start.toEpochSecond()))
                        .addField(15, number(start.plusMonths(1).toEpochSecond()))
                        .addField(1076, number(bgm >= 1 && bgm <= 10 ? bgm : 1));
        var run = player.getRoleCombatSession().current(period(now));
        if (run != null) info.addField(12, number(run.difficulty()));
        // Field 1366 also gates Envisaged Echoes. A synthetic six would enable unearned claims.
        var rewards = progress.getRoleCombatRewards().snapshot(period(now));
        if (rewards.seasonBest() > 0) info.addField(6, number(rewards.seasonBest()));
        if (rewards.best() > 0) info.addField(1366, number(rewards.best()));
        for (int act : rewards.seasonClaimed()) info.mergeVarintField(7, act);
        for (int act : rewards.firstClaimed()) {
            var pair = UnknownFieldSet.newBuilder().addField(1, number(act)).build();
            info.mergeLengthDelimitedField(1720, pair.toByteString());
        }
        if (progress.isRoleCombatShowCard()) info.addField(1568, number(1));
        // The daily fortune is local to the player and does not confer items or combat progress.
        if (progress.getRoleCombatFortuneDay() == day.toEpochDay()) {
            info.addField(5, number(1 + Math.floorMod(day.toEpochDay() + player.getUid(), 40)));
        }
        return UnknownFieldSet.Field.newBuilder()
                .addLengthDelimited(info.build().toByteString())
                .build();
    }

    public static BasePacket snapshot(Player player, Instant now) {
        return new TheatrePacket(
                "RoleCombatDataNotify", UnknownFieldSet.newBuilder().addField(10, schedule(player, now)));
    }

    public static RoleCombatSession48.Run currentRun(Player player) {
        return player.getRoleCombatSession().current(period(Instant.now()));
    }

    private static RoleCombatSession48.Run resume(Player player, Instant now) {
        var month = period(now);
        var session = player.getRoleCombatSession();
        var run = session.current(month);
        if (run != null) return run;
        var saved = player.getPlayerProgress().getRoleCombatRun();
        if (saved == null || !saved.matches(month)) return null;
        if (!session.hasTrialMirrors() && sendTrials(player, true) != 0) return null;
        int result = session.restore(player, month, saved);
        Grasscutter.getLogger().info("[RoleCombat] Restore saved lineup, result={}", result);
        return session.current(month);
    }

    public static void sendSchedule(Player player) {
        if (!RoleCombatRoom48.isOpen(player)) return;
        var now = Instant.now();
        player.getPlayerProgress().getRoleCombatRewards().restoreLegacy(player, period(now));
        var run = resume(player, now);
        player.sendPacket(snapshot(player, now));
        sendEchoes(player);
        // A reconnect can retain the old run on the client. Refresh it at login and
        // on book interaction even if the client never asks for 23928.
        sendRun(player, run);
        Grasscutter.getLogger().info("[RoleCombat] Sync 8638 + 859 + 5954, active={}", run != null);
    }

    /** 4.8 has one seasonal key objective and five Envisaged Echoes levels. */
    public static void sendEchoes(Player player) {
        if (!RoleCombatRoom48.isOpen(player)) return;
        var data = UnknownFieldSet.newBuilder();
        // An unfinished, unclaimed key is still part of the season's denominator.
        data.addField(3, message(UnknownFieldSet.newBuilder().addField(14, number(1))));
        var levels = UnknownFieldSet.Field.newBuilder();
        for (int level = 1; level <= 5; level++) {
            levels.addLengthDelimited(
                    UnknownFieldSet.newBuilder().addField(5, number(level)).build().toByteString());
        }
        data.addField(6, levels.build());
        // The initial two keys are a balance, not two claims against the monthly limit.
        data.addField(8, number(RoleCombatRoom48.echoesOpen(player) ? 2 : 0));
        player.sendPacket(new TheatrePacket("CharMasterInfoNotify", data));
    }

    public static void surrender(Player player, byte[] payload) {
        var now = Instant.now();
        int difficulty = 0;
        int result;
        if (payload.length != 0) result = -1;
        else if (!RoleCombatRoom48.isOpen(player)) result = QUEST_NOT_MET;
        else {
            difficulty = player.getRoleCombatSession().surrender(player, period(now));
            result = difficulty > 0 ? 0 : RoleCombatSession48.SCHEDULE_NOT_MET;
        }
        var reply = UnknownFieldSet.newBuilder().addField(1, number(result));
        if (result == 0) {
            // This server does not award stars for optional objectives.
            reply.addField(7, number(difficulty)).addField(10, number(0));
            player.save();
        }
        player.sendPacket(new TheatrePacket("RoleCombatSurrenderRsp", reply));
        if (result == 0) {
            player.sendPacket(snapshot(player, now));
            sendRun(player, null);
        }
        Grasscutter.getLogger()
                .info(
                        "[RoleCombat] Surrender 8895 -> 3116, result={}, difficulty={}, scene={}",
                        result,
                        difficulty,
                        player.getSceneId());
    }

    public static void sendInfo(Player player) {
        var data = UnknownFieldSet.newBuilder();
        if (RoleCombatRoom48.isOpen(player)) {
            var now = Instant.now();
            var run = resume(player, now);
            syncMirrors(player, run);
            data.addField(7, schedule(player, now));
            data.addField(14, runInfo(run));
            Grasscutter.getLogger().info("[RoleCombat] Info 23928 -> 1892, active={}", run != null);
        } else data.addField(11, number(QUEST_NOT_MET));
        player.sendPacket(new TheatrePacket("RoleCombatGetInfoRsp", data));
    }

    public static void drawFortune(Player player) {
        var result = UnknownFieldSet.newBuilder();
        if (!RoleCombatRoom48.isOpen(player) || player.getSceneId() != RoleCombatRoom48.SCENE) {
            result.addField(14, number(QUEST_NOT_MET));
        } else {
            var now = Instant.now();
            long day = now.atOffset(SERVER_OFFSET).minusHours(4).toLocalDate().toEpochDay();
            var progress = player.getPlayerProgress();
            if (progress.getRoleCombatFortuneDay() != day) {
                progress.setRoleCombatFortuneDay(day);
                player.save();
            }
            player.sendPacket(snapshot(player, now));
        }
        player.sendPacket(new TheatrePacket("RoleCombatGetFortuneRsp", result));
    }

    public static void setParam(Player player, byte[] payload) throws IOException {
        var input = UnknownFieldSet.parseFrom(payload);
        var result = UnknownFieldSet.newBuilder();
        int field = 0;
        long value = -1;
        for (int tag : new int[] {1103, 449, 695}) {
            if (!input.hasField(tag)) continue;
            var values = input.getField(tag).getVarintList();
            if (field != 0 || values.size() != 1) {
                field = 0;
                break;
            }
            field = tag;
            value = values.get(0);
        }
        var progress = player.getPlayerProgress();
        boolean update = false;
        if (!RoleCombatRoom48.isOpen(player)) {
            result.addField(5, number(QUEST_NOT_MET));
        } else if (field == 1103
                && value >= 1
                && value <= 10
                && player.getSceneId() == RoleCombatRoom48.SCENE) {
            update = progress.getRoleCombatBgm() != value;
            progress.setRoleCombatBgm((int) value);
            result.addField(1407, number(value));
        } else if (field == 695 && (value == 0 || value == 1)) {
            update = progress.isRoleCombatShowCard() != (value == 1);
            progress.setRoleCombatShowCard(value == 1);
            result.addField(1958, number(value));
        } else if (field == 449 && value >= 0 && value <= 3) {
            // Dismissing a red point does not change reward eligibility.
            result.addField(1783, number(0));
        } else result.addField(5, number(-1));
        if (update) {
            player.save();
            player.sendPacket(snapshot(player, Instant.now()));
        }
        player.sendPacket(new TheatrePacket("RoleCombatSetParamRsp", result));
    }

    public static void sendRecords(Player player) {
        player.sendPacket(new TheatrePacket("RoleCombatGetRecordRsp", UnknownFieldSet.newBuilder()));
    }

    public static void sendSupportList(Player player) {
        sendSupportList(player, 27282);
    }

    public static void sendSupportList(Player player, int request) {
        // Selection prefetch and the explicit Borrow button both wait for 1880.
        // A public profile showcase does not grant permission to lend a character.
        int result = RoleCombatRoom48.isOpen(player) ? 0 : QUEST_NOT_MET;
        player.sendPacket(
                new TheatrePacket(
                        "RoleCombatGetFriendListRsp",
                        UnknownFieldSet.newBuilder().addField(4, number(result))));
        Grasscutter.getLogger()
                .info("[RoleCombat] Support list {} -> 1880, result={}, count=0", request, result);
    }

    public static void sendBorrowedAvatars(Player player, byte[] payload) {
        // The client only clears its modal wait when request field 12 is echoed in field 7.
        boolean blocking = false;
        int result = 0;
        try {
            var input = CodedInputStream.newInstance(payload);
            for (int tag; (tag = input.readTag()) != 0; ) {
                if (tag == (12 << 3)) blocking = input.readBool();
                else if (tag == ((7 << 3) | 2)) {
                    input.readBytes();
                    result = RoleCombatSession48.RENT_NOT_FOUND;
                } else if (!input.skipField(tag)) {
                    result = -1;
                    break;
                }
            }
        } catch (IOException | RuntimeException malformed) {
            result = -1;
        }
        if (!RoleCombatRoom48.isOpen(player)) result = QUEST_NOT_MET;
        player.sendPacket(
                new TheatrePacket(
                        "RoleCombatGetFriendRentAvatarRsp",
                        UnknownFieldSet.newBuilder()
                                .addField(7, number(blocking ? 1 : 0))
                                .addField(8, number(result))));
        Grasscutter.getLogger()
                .info("[RoleCombat] Borrow 66 -> 22757, blocking={}, result={}", blocking, result);
    }

    private static YearMonth period(Instant now) {
        return YearMonth.from(now.atOffset(SERVER_OFFSET).minusHours(4));
    }

    private static UnknownFieldSet.Field message(UnknownFieldSet.Builder data) {
        return UnknownFieldSet.Field.newBuilder()
                .addLengthDelimited(data.build().toByteString())
                .build();
    }

    private static int scalar(UnknownFieldSet data, int tag) {
        if (!data.hasField(tag)) return 0;
        var values = data.getField(tag).getVarintList();
        if (values.size() != 1) throw new IllegalArgumentException("Invalid theatre scalar");
        return Math.toIntExact(values.get(0));
    }

    private static int readSelection(Player player, Instant now, byte[] payload) throws IOException {
        if (!RoleCombatRoom48.isOpen(player) || player.getSceneId() != RoleCombatRoom48.SCENE)
            return QUEST_NOT_MET;
        if (payload.length > 4096) return -1;
        var request = UnknownFieldSet.parseFrom(payload);
        int difficulty = scalar(request, 12);
        int reserves = RoleCombatSession48.reserveCount(difficulty);
        if (reserves < 0) return RoleCombatSession48.SCHEDULE_NOT_MET;
        var entries = request.getField(13).getLengthDelimitedList();
        if (entries.size() != TRIALS.size() + reserves) return -1;
        var choices = new ArrayList<RoleCombatSession48.Choice>();
        for (var entry : entries) {
            var row = UnknownFieldSet.parseFrom(entry);
            if (row.hasField(12)) return RoleCombatSession48.RENT_NOT_FOUND;
            if (row.hasField(9) == row.hasField(10)) return -1;
            boolean trial = row.hasField(9);
            int id = scalar(row, trial ? 9 : 10);
            int opening = scalar(row, 1);
            if (id <= 0 || (opening != 0 && opening != 1)) return -1;
            choices.add(new RoleCombatSession48.Choice(id, trial, opening == 1));
        }
        var session = player.getRoleCombatSession();
        // On reconnect the client can reuse its selection and skip 20463. Reissue all
        // six previews and build independent mirrors for this login.
        if (!session.hasTrialMirrors()) {
            if (choices.stream().filter(RoleCombatSession48.Choice::opening).count() != TRIALS.size()
                    || choices.stream()
                            .anyMatch(c -> c.trial() && (!c.opening() || !TRIALS.contains(c.id())))) return -1;
            if (sendTrials(player, true) != 0) return -1;
        }
        return session.start(player, period(now), difficulty, choices);
    }

    private static UnknownFieldSet.Field fightCard(int level) {
        return message(UnknownFieldSet.newBuilder().addField(15, number(1)).addField(4, number(level)));
    }

    private static UnknownFieldSet.Field runInfo(RoleCombatSession48.Run run) {
        if (run == null) {
            // A missing run submessage is ignored. NONE with an unselected, empty
            // event page clears the previous login's Continue button and card data.
            return message(
                    UnknownFieldSet.newBuilder()
                            .addField(7, message(UnknownFieldSet.newBuilder().addField(7, number(-1))))
                            .addField(8, number(0)));
        }
        var openings = UnknownFieldSet.Field.newBuilder();
        for (var member : run.cast()) {
            openings.addLengthDelimited(
                    UnknownFieldSet.newBuilder()
                            // The victory animation reads the post-fight use count.
                            .addField(
                                    3,
                                    number(
                                            run.uses(member.avatarId())
                                                    + (run.winningTeam().contains(member.avatarId()) ? 1 : 0)))
                            .addField(5, number(member.trial() ? 2 : 1))
                            .addField(13, number(member.guid()))
                            .build()
                            .toByteString());
        }
        var reserves = UnknownFieldSet.Field.newBuilder();
        for (var member : run.reserves()) {
            reserves.addLengthDelimited(
                    UnknownFieldSet.newBuilder()
                            .addField(2, number(1))
                            .addField(5, number(member.avatarId()))
                            .addField(15, number(member.costume()))
                            .build()
                            .toByteString());
        }
        // The event panel reads both nested objects even for a zero-cost encounter.
        var events = UnknownFieldSet.Field.newBuilder();
        for (int level : run.levels()) {
            events.addLengthDelimited(
                    UnknownFieldSet.newBuilder()
                            .addField(1, number(1))
                            .addField(4, number(1))
                            // PLABAFFMIEI.10 -> BAFJFNHGGPJ.14 overrides the level's base
                            // reward in both card and detail views. Event field 6 is the cost.
                            .addField(
                                    10, message(UnknownFieldSet.newBuilder().addField(14, number(run.reward()))))
                            .addField(12, fightCard(level))
                            .build()
                            .toByteString());
        }
        // IFKAIDIDFHA field 7 is signed. The client treats zero as a choice of the first
        // event, so an unselected page must explicitly carry -1, including on reopen.
        var eventInfo =
                UnknownFieldSet.newBuilder()
                        .addField(5, number(run.canRefresh() ? 1 : 0))
                        .addField(7, number(run.selectedIndex()))
                        .addField(8, events.build());
        var info =
                UnknownFieldSet.newBuilder()
                        .addField(1, number(run.flowers()))
                        .addField(2, openings.build())
                        .addField(11, reserves.build())
                        .addField(15, number(run.act()));
        if (run.hasSelection()) {
            int level = run.levels().get(run.selectedIndex());
            eventInfo.addField(3, fightCard(level));
            info.addField(6, number(level));
        }
        if (run.won()) {
            // The settlement UI checks READY_SELECT_AVATAR in 5954 before it reads
            // the candidate GUIDs in 1764. Both lists must have the same order.
            if (run.lastAct()) {
                info.addField(8, number(4)); // ALL_FINISH
            } else {
                info.addField(8, number(1)).addField(5, candidateGuids(run));
            }
        } else if (run.hasSelection()) {
            info.addField(8, number(3)); // READY_ENTER_FIGHT
        } else {
            info.addField(8, number(2)); // READY_SELECT_CARD
        }
        return message(info.addField(7, message(eventInfo)));
    }

    // NIPEOHLOLEE registers type-3 AvatarInfos by GUID. Formal characters are
    // already registered by AvatarDataNotify. Never replace or delete their GUIDs.
    private static void syncMirrors(Player player, RoleCombatSession48.Run run) {
        var trials =
                run == null
                        ? List.<RoleCombatSession48.Member>of()
                        : run.opening().stream().filter(RoleCombatSession48.Member::trial).toList();
        var current = trials.stream().map(RoleCombatSession48.Member::guid).toList();
        var previous = player.getRoleCombatSession().replacePublishedMirrors(current);
        if (previous.equals(current)) return;
        var removed = previous.stream().filter(guid -> !current.contains(guid)).toList();
        if (!removed.isEmpty()) player.sendPacket(new PacketAvatarDelNotify(removed));
        var added = UnknownFieldSet.Field.newBuilder();
        for (var trial : trials) {
            if (!previous.contains(trial.guid())) added.addLengthDelimited(trial.mirrorInfo());
        }
        var avatars = added.build();
        if (!avatars.getLengthDelimitedList().isEmpty()) {
            player.sendPacket(
                    new TheatrePacket(
                            "MirrorAvatarDataNotify", UnknownFieldSet.newBuilder().addField(6, avatars)));
        }
    }

    private static void sendRun(Player player, RoleCombatSession48.Run run) {
        syncMirrors(player, run);
        player.sendPacket(
                new TheatrePacket(
                        "RoleCombatRunNotify", UnknownFieldSet.newBuilder().addField(14, runInfo(run))));
    }

    public static void startChallenge(Player player, byte[] payload) {
        var now = Instant.now();
        int result;
        try {
            result = readSelection(player, now, payload);
            if (result == 0) {
                // 503 opens the event page immediately. Its state and roster must already exist.
                player.sendPacket(snapshot(player, now));
                sendRun(player, player.getRoleCombatSession().current(period(now)));
            }
        } catch (IOException | RuntimeException e) {
            result = -1;
            Grasscutter.getLogger().warn("[RoleCombat] Invalid start request: {}", e.toString());
        }
        player.sendPacket(
                new TheatrePacket(
                        "RoleCombatStartRsp", UnknownFieldSet.newBuilder().addField(3, number(result))));
        Grasscutter.getLogger().info("[RoleCombat] Start 25653 -> 503, result={}", result);
    }

    // These requests each have one proto3 scalar. An empty payload selects index
    // zero or requests the current offer. Malformed data must never choose a card.
    private static int eventValue(byte[] payload, int field) throws IOException {
        if (payload.length == 0) return 0;
        var input = CodedInputStream.newInstance(payload);
        if (input.readTag() != (field << 3)) throw new IOException("Unexpected event field");
        int value = Math.toIntExact(input.readUInt64());
        if (!input.isAtEnd()) throw new IOException("Multiple event fields");
        return value;
    }

    public static void refreshEvents(Player player, byte[] payload) {
        var month = period(Instant.now());
        var session = player.getRoleCombatSession();
        int result;
        try {
            int value = eventValue(payload, 1);
            if (value != 0 && value != 1) throw new IOException("Invalid refresh flag");
            boolean reroll = value == 1;
            result =
                    !RoleCombatRoom48.isOpen(player) || player.getSceneId() != RoleCombatRoom48.SCENE
                            ? QUEST_NOT_MET
                            : session.refresh(player, month, reroll);
            if (result == 0) sendRun(player, session.current(month));
        } catch (IOException | RuntimeException e) {
            result = -1;
        }
        player.sendPacket(
                new TheatrePacket(
                        "RoleCombatRefreshEventRsp", UnknownFieldSet.newBuilder().addField(1, number(result))));
    }

    // Both team selection and the two claim requests contain one repeated uint32 field.
    private static List<Integer> readIds(byte[] payload, int field) throws IOException {
        if (payload.length > 128) throw new IOException("Too many IDs");
        var ids = new ArrayList<Integer>();
        var input = CodedInputStream.newInstance(payload);
        while (!input.isAtEnd()) {
            int tag = input.readTag();
            if (tag == (field << 3)) ids.add(Math.toIntExact(input.readUInt64()));
            else if (tag == ((field << 3) | 2)) {
                int previous = input.pushLimit(input.readRawVarint32());
                while (!input.isAtEnd()) ids.add(Math.toIntExact(input.readUInt64()));
                input.popLimit(previous);
            } else throw new IOException("Unexpected ID field");
        }
        return ids;
    }

    public static void takeReward(Player player, byte[] payload, boolean first) {
        var now = Instant.now();
        var claim = new RoleCombatRewards48.Claim(QUEST_NOT_MET, List.of());
        if (RoleCombatRoom48.isOpen(player)) {
            try {
                var acts = readIds(payload, first ? 11 : 6);
                claim =
                        player
                                .getPlayerProgress()
                                .getRoleCombatRewards()
                                .claim(player, period(now), first, acts);
            } catch (IOException | ArithmeticException e) {
                claim = new RoleCombatRewards48.Claim(-1, List.of());
            }
        }
        var reply = UnknownFieldSet.newBuilder().addField(first ? 1 : 9, number(claim.result()));
        for (int act : claim.acts()) reply.mergeVarintField(first ? 9 : 3, act);
        // The item hint fills the reward dialog. Its response consumes that list.
        if (claim.result() == 0) player.sendPacket(snapshot(player, now));
        String response = first ? "RoleCombatTakeOneoffRewardRsp" : "RoleCombatTakeRewardRsp";
        player.sendPacket(new TheatrePacket(response, reply));
        Grasscutter.getLogger()
                .info(
                        "[RoleCombat] Claim {} -> {}, uid={}, acts={}, result={}",
                        first ? 730 : 23195,
                        opcode(response),
                        player.getUid(),
                        claim.acts(),
                        claim.result());
    }

    public static void changeTeam(Player player, byte[] payload) {
        int result = -1;
        try {
            result = RoleCombatBattle48.changeTeam(player, readIds(payload, 1));
        } catch (IOException | ArithmeticException e) {
            Grasscutter.getLogger().warn("[RoleCombat] Invalid team request: {}", e.getMessage());
        } catch (RuntimeException e) {
            Grasscutter.getLogger().warn("[RoleCombat] Cannot prepare lineup", e);
        }
        // BDHAGNAAPEE success releases the resource loading coroutine on the team page.
        player.sendPacket(
                new TheatrePacket(
                        "RoleCombatChangeTeamRsp", UnknownFieldSet.newBuilder().addField(5, number(result))));
        Grasscutter.getLogger().info("[RoleCombat] Change team 5243 -> 27291, result={}", result);
    }

    public static void startGallery(Player player, byte[] payload) {
        int result = -1;
        try {
            if (payload.length == 0) result = RoleCombatBattle48.begin(player);
        } catch (RuntimeException e) {
            Grasscutter.getLogger().warn("[RoleCombat] Cannot start fight", e);
        }
        // GHEGIIDIPOP closes the team page only after the client sends IGKDIBDLCJA.
        player.sendPacket(
                new TheatrePacket(
                        "RoleCombatStartGalleryRsp", UnknownFieldSet.newBuilder().addField(9, number(result))));
        Grasscutter.getLogger().info("[RoleCombat] Start gallery 23525 -> 27938, result={}", result);
    }

    public static void viewPhoto(Player player, byte[] payload) throws IOException {
        var ids = UnknownFieldSet.parseFrom(payload).getField(13).getVarintList();
        long id = ids.size() == 1 ? ids.get(0) : 0;
        var manager = player.getActivityManager();
        boolean ok = id > 0 && id <= Integer.MAX_VALUE && manager != null && manager.viewPhoto((int) id);
        var response = UnknownFieldSet.newBuilder();
        if (id > 0 && id <= Integer.MAX_VALUE) response.addField(14, number(id));
        if (!ok) response.addField(9, number(emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_SVR_ERROR_VALUE));
        player.sendPacket(new TheatrePacket("PhotoActivityClientViewRsp", response));
    }

    public static void galleryStarted(Player player, int gallery) {
        // The opening kill-count galleries have no fixed duration.
        player.sendPacket(
                new TheatrePacket(
                        "RoleCombatGalleryStartNotify",
                        UnknownFieldSet.newBuilder()
                                .addField(7, number(Instant.now().getEpochSecond()))
                                .addField(14, number(gallery))
                                .addField(15, number(player.getUid()))));
    }

    private static final int CURRENT_SCORE_ROW = 40803002;
    private static final ByteString CURRENT_SCORE_KEY = ByteString.copyFromUtf8("score");

    // The row's first argument is a key, not a literal. The client replaces #1# with
    // the named scoreboard's current value (field 4). Field 8 tells it which row to redraw.
    private static UnknownFieldSet.Builder currentScoreBoard(int score) {
        return UnknownFieldSet.newBuilder()
                .mergeLengthDelimitedField(1, CURRENT_SCORE_KEY)
                .addField(4, number(score))
                .mergeVarintField(8, CURRENT_SCORE_ROW)
                .mergeLengthDelimitedField(1411, ByteString.EMPTY); // normal scoreboard oneof
    }

    public static void currentBoard(Player player, int gallery, long started) {
        var board = UnknownFieldSet.newBuilder()
                .addField(1, message(currentScoreBoard(0)))
                .mergeVarintField(11, 1);
        for (int id = 40803000; id <= CURRENT_SCORE_ROW; id++) {
            var row = UnknownFieldSet.newBuilder().mergeVarintField(8, id);
            if (id == CURRENT_SCORE_ROW) row.mergeLengthDelimitedField(11, CURRENT_SCORE_KEY);
            board.mergeVarintField(3, id).mergeLengthDelimitedField(9, row.build().toByteString());
        }
        var info = UnknownFieldSet.newBuilder().addField(4, number(gallery))
                .addField(6, number(player.getUid())).addField(9, message(board)).addField(10, number(started));
        player.sendPacket(new TheatrePacket("CurrentGalleryInfoNotify",
                UnknownFieldSet.newBuilder().addField(4, message(info))));
    }

    public static void currentScore(Player player, int gallery, int score) {
        player.sendPacket(new TheatrePacket("CurrentGalleryScoreBoardNotify", UnknownFieldSet.newBuilder()
                .addField(3, message(currentScoreBoard(score))).addField(9, number(gallery))));
    }

    public static void currentResult(Player player, int level, int score, boolean best,
            int regular, int charged, int explosive) {
        // The active gallery handles the result before GalleryStopNotify disposes it.
        player.sendPacket(new TheatrePacket("FairyTalesCurrentSettleNotify", UnknownFieldSet.newBuilder()
                .addField(5, number(1)).addField(7, number(level)).addField(9, number(score))
                .addField(15, number(best ? 1 : 0)).addField(1, number(regular))
                .addField(12, number(charged)).addField(11, number(explosive))));
    }

    /** The 4.8 curve loader consumes a zero-based array index, not a point's editor ID. */
    public static void enterOceanCurrent(Player player, int curveId, float speed) {
        player.sendPacket(new TheatrePacket("EnterOceanCurrentNotify", UnknownFieldSet.newBuilder()
                .addField(6, UnknownFieldSet.Field.newBuilder().addFixed32(Float.floatToIntBits(speed)).build())
                .addField(10, number(curveId))
                .addField(12, number(0))
                .addField(13, number(1))));
    }

    public static void galleryStopped(Player player, int gallery, int reason) {
        player.sendPacket(
                new TheatrePacket(
                        "RoleCombatGalleryStopNotify",
                        UnknownFieldSet.newBuilder()
                                .addField(12, number(reason))
                                .addField(15, number(gallery))));
    }

    /** Native 4.8 DungeonSettleNotify. The generic translator drops the theatre oneof. */
    private static UnknownFieldSet.Field candidateGuids(RoleCombatSession48.Run run) {
        var guids = UnknownFieldSet.Field.newBuilder();
        for (var member : run.candidates()) guids.addVarint(member.guid());
        return guids.build();
    }

    public static void selectAvatar(Player player, byte[] payload) {
        long guid = 0;
        int index = -1;
        try {
            index = eventValue(payload, 2);
            if (RoleCombatRoom48.isOpen(player)) {
                guid = player.getRoleCombatSession().selectAvatar(player, period(Instant.now()), index);
            }
        } catch (IOException | ArithmeticException e) {
            Grasscutter.getLogger().debug("[RoleCombat] Invalid companion choice", e);
        }
        var response = UnknownFieldSet.newBuilder().addField(1, number(guid == 0 ? -1 : 0));
        if (guid != 0) response.addField(6, number(guid));
        // 21615 triggers the client's 6994 request. Wait for that accepted transfer
        // before consuming the victory, even if this request is sent twice.
        player.sendPacket(new TheatrePacket("RoleCombatSelectAvatarRsp", response));
        Grasscutter.getLogger()
                .info("[RoleCombat] Select avatar 27994 -> 21615, index={}, accepted={}", index, guid != 0);
    }

    public static void settleStage(Player player, boolean success, int elapsed, List<Long> team) {
        var run =
                success
                        ? player.getRoleCombatSession().win(player, period(Instant.now()), team)
                        : currentRun(player);
        if (run == null) return;
        if (success) sendRun(player, run);
        int dungeonId = RoleCombatRoom48.dungeonId(player.getSceneId());
        var dungeon = emu.grasscutter.data.GameData.getDungeonDataMap().get(dungeonId);
        int countdown =
                success ? dungeon.getSettleCountdownTime() : dungeon.getFailSettleCountdownTime();
        if (countdown <= 1) countdown = success ? 999 : 30;
        long closeTime = Instant.now().getEpochSecond() + countdown;
        var guids = UnknownFieldSet.Field.newBuilder();
        team.forEach(guids::addVarint);
        var detail =
                UnknownFieldSet.newBuilder()
                        .addField(2, guids.build())
                        .addField(7, number(success ? run.reward() : 0))
                        .addField(13, number(elapsed));
        if (success) {
            if (run.lastAct()) {
                detail
                        .addField(1, number(1))
                        .addField(
                                8, message(UnknownFieldSet.newBuilder().addField(3, number(run.difficulty()))));
            } else if (run.candidates().isEmpty()) {
                detail.addField(6, number(1)); // ALL_AVATAR_SELECTED
            } else {
                detail.addField(9, candidateGuids(run));
            }
        }
        var envelope =
                UnknownFieldSet.newBuilder()
                        .addField(2, number(elapsed))
                        .addField(3, number(dungeonId))
                        .addField(5, number(success ? 1 : 0))
                        .addField(6, number(closeTime))
                        .addField(10, number(success ? 1 : 0))
                        .addField(1864, message(detail));
        player.sendPacket(new TheatrePacket("RoleCombatStageSettleNotify", envelope));
        Grasscutter.getLogger()
                .info(
                        "[RoleCombat] Stage settle 1764, dungeon={}, success={}, elapsed={}, members={}",
                        dungeonId,
                        success,
                        elapsed,
                        team.size());
    }

    public static void replayStage(Player player, byte[] payload, boolean afterFinish) {
        // The reset and again buttons both send empty messages. A new scene
        // token closes the old page and starts the ordinary dungeon handshake.
        int cmd = afterFinish ? 20780 : 5270;
        if (payload.length != 0 || !RoleCombatBattle48.replay(player, afterFinish)) {
            Grasscutter.getLogger()
                    .debug("[RoleCombat] Ignored replay {} in scene {}", cmd, player.getSceneId());
            return;
        }
        sendRun(player, currentRun(player));
        Grasscutter.getLogger()
                .info("[RoleCombat] Replay {} -> 4684 + 5954 in scene {}", cmd, player.getSceneId());
    }

    // Return to Performance can open locally without requesting info or touching the book.
    public static void onStageExit(Player player) {
        var month = period(Instant.now());
        var session = player.getRoleCombatSession();
        var previous = session.current(month);
        if (session.returnToEvents(player, month)) {
            var next = session.current(month);
            if (previous != null && previous.won()) {
                player.save();
                player.sendPacket(snapshot(player, Instant.now()));
            }
            sendRun(player, next);
            Grasscutter.getLogger()
                    .info(
                            "[RoleCombat] Returned to lounge, act={}, flowers={}",
                            next == null ? 0 : next.act(),
                            next == null ? 0 : next.flowers());
        }
    }

    // PostEnterSceneRsp completes the current handshake. Only then can an unfulfilled
    // confirmation from v121 initiate one new transfer without replacing the login token.
    public static void resumePendingStage(Player player) {
        if (!RoleCombatRoom48.isOpen(player)) return;
        var month = period(Instant.now());
        var session = player.getRoleCombatSession();
        var run = session.current(month);
        // A reconnect after victory has no live battle to settle again. Finish the
        // accepted win only after the restored arena's login handshake is complete.
        if (RoleCombatRoom48.isStage(player.getSceneId())
                && run != null
                && run.won()
                && player.getScene().getChallenge() == null) {
            RoleCombatRoom48.enterRestRoom(player);
            return;
        }
        if (session.resumePendingStage(player, month)) {
            sendRun(player, session.current(month));
            Grasscutter.getLogger()
                    .info("[RoleCombat] Resumed pending stage in scene {}", player.getSceneId());
        }
    }

    public static void selectEvent(Player player, byte[] payload) {
        var month = period(Instant.now());
        var session = player.getRoleCombatSession();
        int result = RoleCombatSession48.SCHEDULE_NOT_MET;
        int index = -1;
        if (RoleCombatRoom48.isOpen(player)
                && (player.getSceneId() == RoleCombatRoom48.SCENE
                        || RoleCombatRoom48.isStage(player.getSceneId()))) {
            try {
                index = eventValue(payload, 12);
                result = session.selectEvent(player, month, index);
            } catch (IOException | ArithmeticException e) {
                result = -1;
            }
            // The stage handshake has started. Publish the selected fight before
            // acknowledging so the team editor sees the current encounter.
            if (result == 0) sendRun(player, session.current(month));
        }
        player.sendPacket(
                new TheatrePacket(
                        "RoleCombatSelectEventRsp", UnknownFieldSet.newBuilder().addField(4, number(result))));
        Grasscutter.getLogger()
                .info("[RoleCombat] Select event 21134 -> 2904, index={}, result={}", index, result);
    }

    public static void sendTrials(Player player) {
        sendTrials(player, false);
    }

    private static int sendTrials(Player player, boolean recovery) {
        var data = UnknownFieldSet.newBuilder();
        int result = 0;
        if (!RoleCombatRoom48.isOpen(player)) {
            result = QUEST_NOT_MET;
        } else {
            var previews = UnknownFieldSet.Field.newBuilder();
            var session = player.getRoleCombatSession();
            boolean buildMirrors = !session.hasTrialMirrors();
            var members = new HashMap<Integer, RoleCombatSession48.Member>();
            for (int trialId : TRIALS) {
                try {
                    var trial = RoleCombatTrialPreview48.build(player, trialId);
                    var avatar = RoleCombatTrialPreview48.snapshot(trial);
                    if (buildMirrors) {
                        var mirror = RoleCombatTrialPreview48.mirror(player, trial);
                        members.put(
                                trialId,
                                new RoleCombatSession48.Member(
                                        mirror.getAvatarId(),
                                        mirror.getGuid(),
                                        mirror.getCostumeId(),
                                        trialId,
                                        ByteString.copyFrom(Protocol48.outbound("AvatarInfo", mirror.toByteArray())),
                                        trial));
                    }
                    previews.addLengthDelimited(
                            ByteString.copyFrom(Protocol48.outbound("AvatarInfo", avatar.toByteArray())));
                } catch (IOException | RuntimeException e) {
                    // The client waits for this response before enabling selection. Never send a partial
                    // roster.
                    Grasscutter.getLogger().warn("[RoleCombat] Cannot prepare trial avatar {}", trialId, e);
                    result = -1;
                    break;
                }
            }
            if (result == 0) {
                data.addField(4, previews.build());
                if (buildMirrors) session.setTrialMirrors(members);
            }
        }
        if (result != 0) data.addField(13, number(result));
        if (!recovery || result == 0)
            player.sendPacket(new TheatrePacket("RoleCombatGetTrialAvatarRsp", data));
        Grasscutter.getLogger()
                .info(
                        "[RoleCombat] Selection trials {} -> 26658, result={}, count={}",
                        recovery ? "reconnect" : "20463",
                        result,
                        result == 0 ? TRIALS.size() : 0);
        return result;
    }
}
