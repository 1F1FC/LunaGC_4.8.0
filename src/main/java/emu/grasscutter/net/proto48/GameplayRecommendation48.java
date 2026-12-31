package emu.grasscutter.net.proto48;

import static emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.*;
import static emu.grasscutter.net.proto48.ClientPlayMessages48.integer;

import com.google.protobuf.ByteString;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.GameplayRecommendationSkillResponseOuterClass.GameplayRecommendationSkillResponse;
import java.io.IOException;

/** Native 4.8 recommendation batch. The legacy Java request represents just one avatar. */
public final class GameplayRecommendation48 extends BasePacket {
    public static final int REQUEST = 7386; // BDKKMECGOJC
    private static final int RESPONSE = 28324; // MMKBIIGHBDF
    private static final int ACTIVITY = 12;
    private static final int SKILL = 3;

    private GameplayRecommendation48(UnknownFieldSet.Builder response) {
        super(RESPONSE);
        setData(response.build().toByteArray());
    }

    static int opcode(String name) {
        return switch (name) {
            case "GetGameplayRecommendationBatchReq" -> REQUEST;
            case "GetGameplayRecommendationBatchRsp" -> RESPONSE;
            default -> 0;
        };
    }

    public static void handle(Player player, byte[] payload) throws IOException {
        var request = UnknownFieldSet.parseFrom(payload);
        // In activity mode the outer avatar_id is the activity ID. Other recommendation
        // screens share this opcode and must not receive a Recharge Disk callback.
        int reason = integer(request, 11);
        int activityId = integer(request, 2);
        if (reason != ACTIVITY || activityId != RechargeDiskDetails48.ACTIVITY_ID) return;

        var response =
                UnknownFieldSet.newBuilder().mergeVarintField(6, activityId).mergeVarintField(15, reason);
        if (integer(request, 13) != 0) response.mergeVarintField(11, 1);

        var rows = request.getField(1).getLengthDelimitedList();
        int result = RET_SUCC_VALUE;
        if (!RechargeDiskDetails48.hasOpenLevel(player)) {
            result = RET_ACTIVITY_CLOSE_VALUE;
        } else if (rows.isEmpty()) {
            result = RET_FAIL_VALUE;
        } else {
            // The client discards an empty batch. Keep per-avatar failures local so a
            // missing skill depot cannot prevent all other previews from loading.
            for (var row : rows) {
                response.mergeLengthDelimitedField(7, preview(player, row));
            }
        }
        response.mergeVarintField(3, result);
        player.sendPacket(new GameplayRecommendation48(response));
        Grasscutter.getLogger()
                .info(
                        "[RechargeDisk] activity={} preview 7386 -> 28324 requests={} retcode={}",
                        activityId,
                        rows.size(),
                        result);
    }

    private static ByteString preview(Player player, ByteString bytes) throws IOException {
        var response = UnknownFieldSet.newBuilder();
        try {
            var row = UnknownFieldSet.parseFrom(bytes);
            int avatarId = integer(row, 1);
            int type = integer(row, 14);
            response.mergeVarintField(3, avatarId).mergeVarintField(11, type);
            var requests = row.getField(1835).getLengthDelimitedList();
            if (type != SKILL || requests.size() != 1) {
                return response.mergeVarintField(12, RET_FAIL_VALUE).build().toByteString();
            }

            var avatar = GameData.getAvatarDataMap().get(avatarId);
            if (avatar == null) {
                return response.mergeVarintField(12, RET_AVATAR_ID_ERROR_VALUE).build().toByteString();
            }
            int depotId = integer(UnknownFieldSet.parseFrom(requests.get(0)), 9);
            if (depotId == 0) {
                var owned = player.getAvatars().getAvatarById(avatarId);
                depotId = owned == null ? avatar.getSkillDepotId() : owned.getSkillDepotId();
            }
            var depot = GameData.getAvatarSkillDepotDataMap().get(depotId);
            if (depot == null
                    || depot.getSkills() == null
                    || (depotId != avatar.getSkillDepotId()
                            && (avatar.getCandSkillDepotIds() == null
                                    || !avatar.getCandSkillDepotIds().contains(depotId)))) {
                return response.mergeVarintField(12, RET_NOT_FOUND_CONFIG_VALUE).build().toByteString();
            }

            // Use the local talent slots (normal attack, elemental skill, burst).
            // An alternate sprint is not one of the three upgradeable combat talents.
            var skills = GameplayRecommendationSkillResponse.newBuilder().setSkillDepotId(depotId);
            depot.getSkills().stream()
                    .limit(2)
                    .filter(id -> id != null && id > 0)
                    .forEach(skills::addSkillIdList);
            if (depot.getEnergySkill() > 0) skills.addSkillIdList(depot.getEnergySkill());
            byte[] nativeSkills =
                    Protocol48.outbound("GameplayRecommendationSkillResponse", skills.build().toByteArray());
            response.mergeLengthDelimitedField(1287, ByteString.copyFrom(nativeSkills));
        } catch (InvalidProtocolBufferException malformed) {
            response.mergeVarintField(12, RET_FAIL_VALUE);
        }
        return response.build().toByteString();
    }
}
