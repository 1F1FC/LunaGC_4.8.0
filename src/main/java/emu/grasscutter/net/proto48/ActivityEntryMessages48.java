package emu.grasscutter.net.proto48;

import com.google.protobuf.ByteString;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.PlayerProperty;
import emu.grasscutter.game.world.RoleCombatRoom48;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.AvatarInfoOuterClass.AvatarInfo;
import emu.grasscutter.net.proto.TrialAvatarInfoOuterClass.TrialAvatarInfo;
import emu.grasscutter.utils.helpers.ProtoHelper;
import java.io.IOException;
import java.time.*;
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
            // No active run. The optional run data in field 14 must stay absent.
            data.addField(7, schedule(player, Instant.now()));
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
        // No loaned avatars have been registered.
        player.sendPacket(
                new TheatrePacket("RoleCombatGetFriendListRsp", UnknownFieldSet.newBuilder()));
    }

    public static void sendTrials(Player player) throws IOException {
        var data = UnknownFieldSet.newBuilder();
        if (!RoleCombatRoom48.isOpen(player)) {
            data.addField(13, number(QUEST_NOT_MET));
        } else {
            var previews = UnknownFieldSet.Field.newBuilder();
            for (int trialId : TRIALS) {
                var avatar = preview(player, trialId);
                if (avatar == null) break;
                previews.addLengthDelimited(
                        ByteString.copyFrom(Protocol48.outbound("AvatarInfo", avatar.toByteArray())));
            }
            var list = previews.build();
            if (list.getLengthDelimitedList().size() == TRIALS.size()) data.addField(4, list);
            else data.addField(13, number(-1));
        }
        player.sendPacket(new TheatrePacket("RoleCombatGetTrialAvatarRsp", data));
    }

    // Preview-only. TeamManager.addTrialAvatar would modify the live party and send equip
    // notifications.
    private static AvatarInfo preview(Player player, int trialId) {
        var trial = GameData.getTrialAvatarDataMap().get(trialId);
        if (trial == null || trial.getTrialAvatarParamList().size() < 2) return null;
        int id = trial.getTrialAvatarParamList().get(0);
        int level = trial.getTrialAvatarParamList().get(1);
        var avatar = GameData.getAvatarDataMap().get(id);
        if (avatar == null) return null;
        var depot = GameData.getAvatarSkillDepotDataMap().get(avatar.getSkillDepotId());
        var template = GameData.getTrialAvatarTemplateDataMap().get(level);
        var info =
                AvatarInfo.newBuilder()
                        .setAvatarId(id)
                        .setAvatarType(2)
                        .setLifeState(1)
                        .setGuid(player.getNextGameGuid())
                        .setSkillDepotId(avatar.getSkillDepotId())
                        .setWearingFlycloakId(140001)
                        .setTrialAvatarInfo(TrialAvatarInfo.newBuilder().setTrialAvatarId(trialId))
                        .putPropMap(
                                PlayerProperty.PROP_LEVEL.getId(),
                                ProtoHelper.newPropValue(PlayerProperty.PROP_LEVEL, level))
                        .putPropMap(
                                PlayerProperty.PROP_BREAK_LEVEL.getId(),
                                ProtoHelper.newPropValue(
                                        PlayerProperty.PROP_BREAK_LEVEL, Avatar.getMinPromoteLevel(level)));
        if (depot != null && template != null) {
            depot
                    .getSkillsAndEnergySkill()
                    .forEach(skill -> info.putSkillLevelMap(skill, template.getTrialAvatarSkillLevel()));
        }
        return info.build();
    }
}
