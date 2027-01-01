package emu.grasscutter.net.proto48;

import static emu.grasscutter.net.proto48.ClientPlayMessages48.integer;

import com.google.protobuf.ByteString;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.dungeons.DungeonSystem;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.server.packet.send.PacketAvatarDelNotify;
import java.io.IOException;
import java.util.*;

/** Native 4.8 activity 5202. The preview key is an ActivityTrialAvatar row, not a level ID. */
public final class RechargeDiskMessages48 extends BasePacket {
    public static final int PREVIEW = 25359, ENTER = 22252;
    private static final int CLOSED = 13471, BAD_BUILD = 13472, WRONG_SCENE = 13473;

    static int opcode(String name) {
        return switch (name) {
            case "RechargeDiskGetTrialAvatarReq" -> PREVIEW; // MIJIEGNPAHO
            case "RechargeDiskGetTrialAvatarRsp" -> 20725; // ONINPNANJCC
            case "RechargeDiskEnterDungeonReq" -> ENTER; // OKPKFHJHPHF
            case "RechargeDiskEnterDungeonRsp" -> 3495; // CFFNPKJKCOH
            case "RechargeDiskDungeonInfoNotify" -> 5128; // JLBCDGDAOHI
            default -> 0;
        };
    }

    private RechargeDiskMessages48(int cmd, UnknownFieldSet.Builder data) {
        super(cmd);
        setData(data.build().toByteArray());
    }

    private static ByteString avatarInfo(Avatar avatar) throws IOException {
        return ByteString.copyFrom(Protocol48.outbound("AvatarInfo",
                RoleCombatTrialPreview48.snapshot(avatar).toByteArray()));
    }

    public static void preview(Player player, byte[] payload) {
        int key = 0, result = BAD_BUILD;
        var response = UnknownFieldSet.newBuilder();
        try {
            key = integer(UnknownFieldSet.parseFrom(payload), 8);
            var level = RechargeDiskDetails48.findLevel(key, true);
            if (!RechargeDiskDetails48.isOpen(player, level)) {
                result = CLOSED;
            } else {
                // Publish the entire roster atomically. No grants, saves or equipment notifications.
                var avatars = UnknownFieldSet.Field.newBuilder();
                for (int id : level.trialIds) {
                    avatars.addLengthDelimited(avatarInfo(RoleCombatTrialPreview48.build(player, id)));
                }
                response.addField(11, avatars.build());
                result = 0;
            }
        } catch (IOException | RuntimeException error) {
            Grasscutter.getLogger().warn("[RechargeDisk] Cannot prepare preview {}", key, error);
        }
        response.mergeVarintField(6, key).mergeVarintField(10, result);
        player.sendPacket(new RechargeDiskMessages48(opcode("RechargeDiskGetTrialAvatarRsp"), response));
        Grasscutter.getLogger().info("[RechargeDisk] trial preview 25359 -> 20725 key={} retcode={}", key, result);
    }

    private record Round(List<Avatar> members, int firstBuff, int secondBuff) {}

    /** One single-player dungeon, including independent copies of the chosen trials. */
    public static final class Run {
        private final int level, difficulty, energy;
        private final UnknownFieldSet build;
        private final List<Round> rounds = new ArrayList<>();
        private final Map<Integer, Avatar> trials = new LinkedHashMap<>();

        private Run(Player player, RechargeDiskDetails48.Level config, UnknownFieldSet build)
                throws IOException {
            this.build = build;
            this.level = config.levelId;
            this.difficulty = integer(build, 5);
            this.energy = integer(build, 14);
            var teams = build.getField(6).getLengthDelimitedList();
            if (difficulty < 1 || difficulty > 3 || teams.size() != 3 || energy < 0) {
                throw new IllegalArgumentException("Invalid difficulty or round count");
            }
            for (var bytes : teams) {
                var team = UnknownFieldSet.parseFrom(bytes);
                var slots = team.getField(2).getLengthDelimitedList();
                if (slots.isEmpty() || slots.size() > 4) throw new IllegalArgumentException("Team size");
                var members = new ArrayList<Avatar>();
                var unique = new HashSet<Integer>();
                for (var slot : slots) {
                    var row = UnknownFieldSet.parseFrom(slot);
                    int id = integer(row, 5), trial = integer(row, 14);
                    if (id <= 0 || !unique.add(id) || (trial != 0 && trial != 1)) {
                        throw new IllegalArgumentException("Invalid member");
                    }
                    Avatar avatar;
                    if (trial == 1) {
                        avatar = trials.get(id);
                        if (avatar == null) {
                            int trialId = config.trialIds.stream()
                                    .filter(t -> GameData.getTrialAvatarDataMap().get(t.intValue())
                                            .getTrialAvatarParamList().get(0).intValue() == id)
                                    .findFirst().orElseThrow(() -> new IllegalArgumentException("Off-roster trial"));
                            avatar = RoleCombatTrialPreview48.build(player, trialId);
                            avatar.setAvatarType(3);
                            trials.put(id, avatar);
                        }
                    } else {
                        avatar = player.getAvatars().getAvatarById(id);
                        if (avatar == null) throw new IllegalArgumentException("Unowned avatar");
                    }
                    members.add(avatar);
                }
                int first = integer(team, 6), second = integer(team, 7);
                if (first < 0 || first > 14 || second < 0 || second > 14) {
                    throw new IllegalArgumentException("Invalid buff");
                }
                rounds.add(new Round(List.copyOf(members), first, second));
            }
        }

        public int monsterLevel() {
            return switch (difficulty) { case 1 -> 40; case 2 -> 70; default -> 90; };
        }

        public boolean prepare(Player player, int sceneId) {
            var initial = rounds.get(0).members();
            var overrides = new HashMap<Integer, Avatar>();
            for (var avatar : initial) {
                if (avatar.getTrialAvatarId() != 0) overrides.put(avatar.getAvatarId(), avatar);
            }
            return player.getTeamManager().prepareSceneTeam(sceneId,
                    initial.stream().map(Avatar::getAvatarId).toList(), overrides);
        }

        private RechargeDiskMessages48 mirrors() throws IOException {
            if (trials.isEmpty()) return null;
            var data = UnknownFieldSet.newBuilder();
            for (var avatar : trials.values()) data.mergeLengthDelimitedField(6, avatarInfo(avatar));
            return new RechargeDiskMessages48(Protocol48.opcode("MirrorAvatarDataNotify"), data);
        }

        public void removeMirrors(Player player) {
            if (!trials.isEmpty()) player.sendPacket(new PacketAvatarDelNotify(
                    trials.values().stream().map(Avatar::getGuid).toList()));
        }

        public boolean switchRound(Player player, int index) {
            if (!player.getTeamManager().switchSceneLineup(rounds.get(index).members())) return false;
            notifyRound(player, index);
            return true;
        }

        public void notifyFirstRound(Player player) {
            notifyRound(player, 0);
        }

        private void notifyRound(Player player, int index) {
            var round = rounds.get(index);
            var data = UnknownFieldSet.newBuilder()
                    .mergeVarintField(1, difficulty).mergeVarintField(4, level)
                    .mergeVarintField(3, round.firstBuff()).mergeVarintField(11, round.secondBuff())
                    .mergeVarintField(7, energy).mergeVarintField(14, index + 1);
            player.sendPacket(new RechargeDiskMessages48(opcode("RechargeDiskDungeonInfoNotify"), data));
        }
    }

    public static void enter(Player player, DungeonSystem dungeons, byte[] payload) {
        int level = 0, result = BAD_BUILD;
        try {
            var request = UnknownFieldSet.parseFrom(payload);
            level = integer(request, 12);
            var builds = request.getField(9).getLengthDelimitedList();
            if (builds.size() == 1) {
                result = enter(player, dungeons, level, UnknownFieldSet.parseFrom(builds.get(0)));
            }
        } catch (IllegalArgumentException | com.google.protobuf.InvalidProtocolBufferException malformed) {
            result = BAD_BUILD;
        } catch (IOException | RuntimeException error) {
            result = -1;
            Grasscutter.getLogger().warn("[RechargeDisk] Entry failed for level {}", level, error);
        }
        player.sendPacket(new RechargeDiskMessages48(opcode("RechargeDiskEnterDungeonRsp"),
                UnknownFieldSet.newBuilder().mergeVarintField(15, result)));
        Grasscutter.getLogger().info("[RechargeDisk] enter 22252 -> 3495 level={} retcode={}", level, result);
    }

    private static int enter(Player player, DungeonSystem dungeons, int levelId, UnknownFieldSet build)
            throws IOException {
        var level = RechargeDiskDetails48.findLevel(levelId, false);
        if (!RechargeDiskDetails48.isOpen(player, level)) return CLOSED;
        var source = player.getScene();
        if (source == null || player.isInMultiplayer()) return WRONG_SCENE;
        var dungeon = GameData.getDungeonDataMap().get(level.dungeonId);
        int sceneId = dungeon.getSceneId();
        if (source.getId() == sceneId && source.getDungeonManager() != null) {
            var previous = source.getDungeonManager().getRechargeDisk();
            return previous != null && previous.build.equals(build) ? 0 : WRONG_SCENE;
        }
        if (source.getId() != 3 || !GameData.getSceneDataMap().containsKey(sceneId)
                || !GameData.getDungeonPassConfigDataMap().containsKey(dungeon.getPassCond())) return WRONG_SCENE;
        var run = new Run(player, level, build);
        var mirrors = run.mirrors();
        if (!run.prepare(player, sceneId)) return WRONG_SCENE;
        boolean transferred = false;
        try {
            // The teleport event can reject the transfer even if enterDungeon returns true.
            if (!dungeons.enterDungeon(player, 1344, level.dungeonId, false)) return WRONG_SCENE;
            var destination = player.getScene();
            if (destination == null || destination == source || destination.getId() != sceneId
                    || destination.getDungeonManager() == null) return WRONG_SCENE;
            destination.setPrevScene(3);
            destination.setPrevScenePoint(1344);
            destination.getDungeonManager().setRechargeDisk(run);
            transferred = true;
            if (mirrors != null) player.sendPacket(mirrors);
            run.notifyFirstRound(player);
            return 0;
        } finally {
            if (!transferred) player.getTeamManager().cancelSceneTeam();
        }
    }
}
