package emu.grasscutter.net.proto48;

import com.google.protobuf.ByteString;
import com.google.protobuf.CodedInputStream;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.world.RoleCombatRoom48;
import emu.grasscutter.game.world.RoleCombatSession48;
import emu.grasscutter.net.packet.BasePacket;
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
            case "RoleCombatGetFriendRentAvatarRsp" -> 22757;
            case "RoleCombatStartRsp" -> 503;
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

    public static void sendSchedule(Player player) {
        if (RoleCombatRoom48.isOpen(player)) player.sendPacket(snapshot(player, Instant.now()));
    }

    public static void sendInfo(Player player) {
        var data = UnknownFieldSet.newBuilder();
        if (RoleCombatRoom48.isOpen(player)) {
            var now = Instant.now();
            data.addField(7, schedule(player, now));
            var run = player.getRoleCombatSession().current(period(now));
            if (run != null) data.addField(14, runInfo(run));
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
            // No unclaimed rewards or new records in the initial schedule.
            result.addField(1783, number(0));
        } else result.addField(5, number(-1));
        if (update) {
            player.save();
            sendSchedule(player);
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
        var entries = request.getField(13).getLengthDelimitedList();
        if (entries.isEmpty() || entries.size() > 18) return -1;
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
        return player.getRoleCombatSession().start(player, period(now), scalar(request, 12), choices);
    }

    private static UnknownFieldSet.Field runInfo(RoleCombatSession48.Run run) {
        var openings = UnknownFieldSet.Field.newBuilder();
        for (var member : run.opening()) {
            openings.addLengthDelimited(
                    UnknownFieldSet.newBuilder()
                            .addField(5, number(member.trial() ? 2 : 1))
                            .addField(13, number(member.guid()))
                            .build()
                            .toByteString());
        }
        var reserves = UnknownFieldSet.Field.newBuilder();
        for (var member : run.backup()) {
            reserves.addLengthDelimited(
                    UnknownFieldSet.newBuilder()
                            .addField(2, number(1))
                            .addField(5, number(member.avatarId()))
                            .addField(15, number(member.costume()))
                            .build()
                            .toByteString());
        }
        // 4.8 RoleCombatLevel rows 121–125 share tag 21. Supply the nested fight and
        // effect objects that the event panel reads even for a zero-cost encounter.
        var events = UnknownFieldSet.Field.newBuilder();
        for (int level : run.refreshed() ? new int[] {124, 125, 121} : new int[] {121, 122, 123}) {
            var fight = UnknownFieldSet.newBuilder().addField(15, number(1)).addField(4, number(level));
            events.addLengthDelimited(
                    UnknownFieldSet.newBuilder()
                            .addField(1, number(1))
                            .addField(4, number(1))
                            .addField(10, message(UnknownFieldSet.newBuilder()))
                            .addField(12, message(fight))
                            .build()
                            .toByteString());
        }
        var eventInfo = UnknownFieldSet.newBuilder().addField(8, events.build());
        return message(
                UnknownFieldSet.newBuilder()
                        .addField(1, number(100))
                        .addField(2, openings.build())
                        .addField(7, message(eventInfo))
                        .addField(8, number(2)) // READY_SELECT_CARD
                        .addField(11, reserves.build())
                        .addField(15, number(1)));
    }

    private static void sendRun(Player player, RoleCombatSession48.Run run) {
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

    public static void refreshEvents(Player player, byte[] payload) {
        var month = period(Instant.now());
        var session = player.getRoleCombatSession();
        int result;
        try {
            boolean reroll = scalar(UnknownFieldSet.parseFrom(payload), 1) != 0;
            result =
                    !RoleCombatRoom48.isOpen(player) || player.getSceneId() != RoleCombatRoom48.SCENE
                            ? QUEST_NOT_MET
                            : session.refresh(month, reroll);
            if (result == 0) sendRun(player, session.current(month));
        } catch (IOException | RuntimeException e) {
            result = -1;
        }
        player.sendPacket(
                new TheatrePacket(
                        "RoleCombatRefreshEventRsp", UnknownFieldSet.newBuilder().addField(1, number(result))));
    }

    public static void selectEvent(Player player, byte[] payload) {
        // The installed scenes lack their fight groups. Acknowledge the click without
        // transferring the player to an empty dungeon or charging theatre currency.
        int result = RoleCombatSession48.SCHEDULE_NOT_MET;
        if (RoleCombatRoom48.isOpen(player)
                && player.getSceneId() == RoleCombatRoom48.SCENE
                && player.getRoleCombatSession().current(period(Instant.now())) != null) {
            try {
                int index = scalar(UnknownFieldSet.parseFrom(payload), 12);
                result = index >= 0 && index < 3 ? 142 : -1;
            } catch (IOException | RuntimeException e) {
                result = -1;
            }
        }
        player.sendPacket(
                new TheatrePacket(
                        "RoleCombatSelectEventRsp", UnknownFieldSet.newBuilder().addField(4, number(result))));
    }

    public static void sendTrials(Player player) {
        var data = UnknownFieldSet.newBuilder();
        int result = 0;
        if (!RoleCombatRoom48.isOpen(player)) {
            result = QUEST_NOT_MET;
        } else {
            var previews = UnknownFieldSet.Field.newBuilder();
            var members = new HashMap<Integer, RoleCombatSession48.Member>();
            for (int trialId : TRIALS) {
                try {
                    var avatar = RoleCombatTrialPreview48.build(player, trialId);
                    members.put(
                            trialId,
                            new RoleCombatSession48.Member(
                                    avatar.getAvatarId(), avatar.getGuid(), avatar.getCostumeId(), true));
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
                player.getRoleCombatSession().setPreviews(members);
            }
        }
        if (result != 0) data.addField(13, number(result));
        player.sendPacket(new TheatrePacket("RoleCombatGetTrialAvatarRsp", data));
        Grasscutter.getLogger()
                .info(
                        "[RoleCombat] Selection trials 20463 -> 26658, result={}, count={}",
                        result,
                        result == 0 ? TRIALS.size() : 0);
    }
}
