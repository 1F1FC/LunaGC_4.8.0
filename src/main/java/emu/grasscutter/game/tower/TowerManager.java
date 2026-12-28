package emu.grasscutter.game.tower;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.tower.TowerLevelData;
import emu.grasscutter.game.dungeons.*;
import emu.grasscutter.game.player.*;
import emu.grasscutter.server.packet.send.*;
import java.util.*;
import lombok.*;

public class TowerManager extends BasePlayerManager {
    private int currentPossibleStars = 0;
    @Getter private boolean inProgress;
    @Getter private int currentTimeLimit;

    public TowerManager(Player player) {
        super(player);
    }

    public TowerData getTowerData() {
        return this.getPlayer().getTowerData();
    }

    /** Populate the floor list even when the page is opened without an entrance interaction. */
    public void onPlayerLogin() {
        var system = player.getServer().getTowerSystem();
        repairLegacyProgress();
        player.sendPacket(new PacketTowerBriefDataNotify(system, this));
        sendAllData(false);
    }

    /** Recover clears that older builds stored as chamber 4/5/6 on the preceding floor. */
    public void repairLegacyProgress() {
        var floors = player.getServer().getTowerSystem().getAllFloors();
        var records = getRecordMap();
        boolean changed = false;
        for (var record : new ArrayList<>(records.values())) {
            var floor = GameData.getTowerFloorDataMap().get(record.getFloorId());
            if (floor == null || record.getPassedLevelMap() == null) continue;
            for (var clear : new HashMap<>(record.getPassedLevelMap()).entrySet()) {
                var level = GameData.getTowerLevelDataMap().get((int) clear.getKey());
                if (level == null || level.getLevelGroupId() == floor.getLevelGroupId()) continue;
                var destinations =
                        floors.stream()
                                .map(id -> GameData.getTowerFloorDataMap().get((int) id))
                                .filter(Objects::nonNull)
                                .filter(candidate -> candidate.getLevelGroupId() == level.getLevelGroupId())
                                .toList();
                if (destinations.size() != 1) continue;
                var target =
                        records.computeIfAbsent(destinations.get(0).getFloorId(), TowerLevelRecord::new);
                if (target.getPassedLevelMap() == null) continue;
                target.getPassedLevelMap().merge(clear.getKey(), clear.getValue(), Math::max);
                record.getPassedLevelMap().remove(clear.getKey());
                changed = true;
            }
        }
        for (int i = 0; i + 1 < floors.size(); i++) {
            int id = floors.get(i);
            var record = records.get(id);
            var floor = GameData.getTowerFloorDataMap().get(id);
            if (record == null
                    || floor == null
                    || record.getPassedLevelMap() == null
                    || record.getStarCount() < 6) continue;
            var levels =
                    GameData.getTowerLevelDataMap().values().stream()
                            .filter(level -> level.getLevelGroupId() == floor.getLevelGroupId())
                            .toList();
            if (levels.isEmpty()
                    || levels.stream()
                            .anyMatch(level -> !record.getPassedLevelMap().containsKey(level.getId()))) continue;
            int next = floors.get(i + 1);
            if (!records.containsKey(next)) {
                records.put(next, new TowerLevelRecord(next));
                changed = true;
            }
        }
        if (changed) {
            player.save();
            Grasscutter.getLogger()
                    .info("[Tower48] repaired legacy floor records uid={}", player.getUid());
        }
    }

    public synchronized void sendAllData(boolean interact) {
        var system = player.getServer().getTowerSystem();
        int scheduleId = system.getCurrentTowerScheduleData().getScheduleId();
        var data = getTowerData();
        boolean firstInteract = interact && data.lastInteractedScheduleId != scheduleId;
        // Build first: a failed response must not consume the first interaction.
        Grasscutter.getLogger()
                .info("[Tower48] schedule={} interact={} first={}", scheduleId, interact, firstInteract);
        var response = new PacketTowerAllDataRsp(system, this, firstInteract);
        if (firstInteract) {
            data.lastInteractedScheduleId = scheduleId;
            player.save();
        }
        player.sendPacket(response);
    }

    public int getCurrentFloorId() {
        return this.getTowerData().currentFloorId;
    }

    /** floor number: 1 - 12 * */
    public int getCurrentFloorNumber() {
        return GameData.getTowerFloorDataMap().get(getCurrentFloorId()).getFloorIndex();
    }

    public int getCurrentLevelId() {
        var level = getCurrentTowerLevelDataMap();
        return level == null ? 0 : level.getId();
    }

    /** form 1-3 */
    public int getCurrentLevel() {
        return this.getTowerData().currentLevel + 1;
    }

    public void onTick() {
        var challenge = player.getScene().getChallenge();
        if (!inProgress || challenge == null || !challenge.inProgress()) return;

        // Check star conditions and notify client if any failed.
        int stars = getCurLevelStars();
        while (stars < currentPossibleStars) {
            player
                    .getSession()
                    .send(
                            new PacketTowerLevelStarCondNotify(
                                    getTowerData().currentFloorId, getCurrentLevel(), currentPossibleStars));
            currentPossibleStars--;
        }
    }

    public void onBegin() {
        var challenge = player.getScene().getChallenge();
        inProgress = true;
        currentTimeLimit = challenge.getTimeLimit();
    }

    public void onEnd() {
        inProgress = false;
    }

    public Map<Integer, TowerLevelRecord> getRecordMap() {
        Map<Integer, TowerLevelRecord> recordMap = getTowerData().recordMap;
        if (recordMap == null) {
            recordMap = new HashMap<>();
            getTowerData().recordMap = recordMap;
        }
        // Old saves can retain later floors but lose the entrance record. It is always open.
        recordMap.computeIfAbsent(1001, TowerLevelRecord::new);
        return recordMap;
    }

    public synchronized emu.grasscutter.net.proto.RetcodeOuterClass.Retcode claimStarRewards(
            int floor) {
        var record = getRecordMap().get(floor);
        var definition = GameData.getTowerFloorDataMap().get(floor);
        if (record == null || definition == null)
            return emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_FAIL;
        int[] rewards = {
            definition.getRewardIdThreeStars(),
            definition.getRewardIdSixStars(),
            definition.getRewardIdNineStars()
        };
        int progress = record.getFloorStarRewardProgress();
        var items = new ArrayList<emu.grasscutter.game.inventory.GameItem>();
        for (int i = 0; i < rewards.length; i++) {
            if (record.getStarCount() < (i + 1) * 3 || (progress & (1 << i)) != 0) continue;
            var reward = emu.grasscutter.game.inventory.RewardGrant.resolve(rewards[i]);
            if (reward == null) return emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_SVR_ERROR;
            items.addAll(reward);
            progress |= 1 << i;
        }
        if (items.isEmpty())
            return emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_REWARD_HAS_TAKEN;
        if (!emu.grasscutter.game.inventory.InventoryCapacity50.canReceive(
                player.getInventory(), items))
            return emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_ITEM_EXCEED_LIMIT;
        player
                .getInventory()
                .addItems(items, emu.grasscutter.game.props.ActionReason.TowerFloorStarReward);
        record.setFloorStarRewardProgress(progress);
        player.save();
        player.sendPacket(new PacketTowerFloorRecordChangeNotify(record));
        return emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_SUCC;
    }

    public void teamSelect(int floor, List<List<Long>> towerTeams) {
        var floorData = GameData.getTowerFloorDataMap().get(floor);
        getTowerData().currentFloorId = floorData.getFloorId();
        getTowerData().currentLevel = 0;
        getTowerData().currentLevelId =
                GameData.getTowerLevelDataMap().values().stream()
                        .filter(
                                x -> x.getLevelGroupId() == floorData.getLevelGroupId() && x.getLevelIndex() == 1)
                        .findFirst()
                        .map(TowerLevelData::getId)
                        .orElse(0);

        if (getTowerData().entryScene == 0) {
            getTowerData().entryScene = player.getSceneId();
        }

        player.getTeamManager().setupTemporaryTeam(towerTeams);
    }

    public TowerLevelData getCurrentTowerLevelDataMap() {
        var floor = GameData.getTowerFloorDataMap().get(getCurrentFloorId());
        if (floor == null) return null;
        return GameData.getTowerLevelDataMap().values().stream()
                .filter(
                        level ->
                                level.getLevelGroupId() == floor.getLevelGroupId()
                                        && level.getLevelIndex() == getCurrentLevel())
                .findFirst()
                .orElse(null);
    }

    public int getCurrentMonsterLevel() {
        // monsterLevel given in TowerLevelExcelConfigData.json is off by one.
        return getCurrentTowerLevelDataMap().getMonsterLevel() + 1;
    }

    public void enterLevel(int enterPointId) {
        var levelData = getCurrentTowerLevelDataMap();
        if (levelData == null) {
            Grasscutter.getLogger()
                    .warn(
                            "[Tower48] rejected entry uid={} floor={} level={}",
                            player.getUid(),
                            getCurrentFloorId(),
                            getCurrentLevel());
            player.sendPacket(
                    new PacketTowerEnterLevelRsp(
                            emu.grasscutter.net.proto.RetcodeOuterClass.Retcode.RET_FAIL));
            return;
        }

        var dungeonId = levelData.getDungeonId();

        notifyCurLevelRecordChange();
        // use team user choose
        player.getTeamManager().useTemporaryTeam(0);
        player
                .getServer()
                .getDungeonSystem()
                .handoffDungeon(player, dungeonId, List.of(new TowerDungeonSettleListener()));

        // make sure user can exit dungeon correctly
        player.getScene().setPrevScene(getTowerData().entryScene);
        player.getScene().setPrevScenePoint(enterPointId);

        player
                .getSession()
                .send(new PacketTowerEnterLevelRsp(getTowerData().currentFloorId, getCurrentLevel()));
        // stop using skill
        player.getSession().send(new PacketCanUseSkillNotify(false));
        // notify the cond of stars
        currentPossibleStars = 3;
        player
                .getSession()
                .send(
                        new PacketTowerLevelStarCondNotify(
                                getTowerData().currentFloorId, getCurrentLevel(), currentPossibleStars + 1));
    }

    public void notifyCurLevelRecordChange() {
        player
                .getSession()
                .send(
                        new PacketTowerCurLevelRecordChangeNotify(
                                getTowerData().currentFloorId, getCurrentLevel()));
    }

    public int getCurLevelStars() {
        var scene = player.getScene();
        var challenge = scene.getChallenge();
        if (challenge == null) {
            Grasscutter.getLogger().error("getCurLevelStars: no challenge registered!");
            return 0;
        }

        var levelData = getCurrentTowerLevelDataMap();
        // 0-based indexing. "star" = 0 means checking for 1-star conditions.
        int star;
        for (star = 2; star >= 0; star--) {
            var cond = levelData.getCondType(star);
            if (cond == TowerLevelData.TowerCondType.TOWER_COND_CHALLENGE_LEFT_TIME_MORE_THAN) {
                var params = levelData.getTimeCond(star);
                var timeRemaining =
                        challenge.getTimeLimit() - (scene.getSceneTimeSeconds() - challenge.getStartedAt());
                if (timeRemaining >= params.getMinimumTimeInSeconds()) {
                    break;
                }
            } else if (cond == TowerLevelData.TowerCondType.TOWER_COND_LEFT_HP_GREATER_THAN) {
                var params = levelData.getHpCond(star);
                var hpPercent = challenge.getGuardEntityHpPercent();
                if (hpPercent >= params.getMinimumHpPercentage()) {
                    break;
                }
            } else {
                Grasscutter.getLogger()
                        .error(
                                "getCurLevelStars: Tower level {} has no or unknown condition defined for {} stars",
                                getCurrentLevelId(),
                                star + 1);
                continue;
            }
        }
        return star + 1;
    }

    public void notifyCurLevelRecordChangeWhenDone(int stars) {
        var level = getCurrentTowerLevelDataMap();
        if (level == null) return;
        Map<Integer, TowerLevelRecord> recordMap = this.getRecordMap();
        int currentFloorId = getTowerData().currentFloorId;
        var record = recordMap.computeIfAbsent(currentFloorId, TowerLevelRecord::new);
        // A zero-star clear still counts as a completed chamber. Keep better old scores.
        record.getPassedLevelMap().merge(level.getId(), stars, Math::max);

        this.getTowerData().currentLevel++;

        if (this.hasNextLevel()) {
            notifyCurLevelRecordChange();
        } else if (hasNextFloor()) {
            // Unlock the next floor in the client too. Its team selection starts a new run;
            // an enter-level request alone must never become a fourth chamber here.
            var nextFloorId = this.getNextFloorId();
            var nextRecord = recordMap.computeIfAbsent(nextFloorId, TowerLevelRecord::new);
            player.sendPacket(new PacketTowerFloorRecordChangeNotify(nextRecord));
        }
        player.save();
    }

    public boolean hasNextLevel() {
        return getCurrentTowerLevelDataMap() != null;
    }

    public int getNextFloorId() {
        return this.player
                .getServer()
                .getTowerSystem()
                .getNextFloorId(this.getTowerData().currentFloorId);
    }

    public boolean hasNextFloor() {
        var record = getRecordMap().get(getCurrentFloorId());
        return getNextFloorId() > 0 && record != null && record.getStarCount() >= 6;
    }

    public void clearEntry() {
        getTowerData().entryScene = 0;
    }

    public boolean canEnterScheduleFloor() {
        Map<Integer, TowerLevelRecord> recordMap = this.getRecordMap();
        if (!recordMap.containsKey(this.player.getServer().getTowerSystem().getLastEntranceFloor())) {
            return false;
        }
        return recordMap
                        .get(this.player.getServer().getTowerSystem().getLastEntranceFloor())
                        .getStarCount()
                >= 6;
    }

    public void mirrorTeamSetUp(int teamId) {
        // use team user choose
        player.getTeamManager().useTemporaryTeam(teamId);
        player.sendPacket(new PacketTowerMiddleLevelChangeTeamNotify());
    }
}
