package emu.grasscutter.game.home;

import dev.morphia.annotations.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.HomeWorldLevelData;
import emu.grasscutter.data.excels.scene.SceneData;
import emu.grasscutter.database.DatabaseHelper;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.SceneType;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.net.proto.HomeAvatarTalkFinishInfoOuterClass.HomeAvatarTalkFinishInfo;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.IntSets;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Data;
import lombok.experimental.FieldDefaults;

@Entity(value = "homes", useDiscriminator = false)
@Data
@FieldDefaults(level = AccessLevel.PRIVATE)
@Builder(builderMethodName = "of")
public class GameHome {
    public static final Set<Integer> HOME_SCENE_IDS =
            GameData.getSceneDataMap().values().stream()
                    .filter(
                            sceneData ->
                                    sceneData.getSceneType() == SceneType.SCENE_HOME_WORLD
                                            || sceneData.getSceneType() == SceneType.SCENE_HOME_ROOM)
                    .map(SceneData::getId)
                    .collect(Collectors.toUnmodifiableSet());
    public static final Set<Integer> HOME_MODULE_IDS =
            GameData.getHomeWorldModuleDataMap().isEmpty()
                    ? IntSets.fromTo(1, 6)
                    : GameData.getHomeWorldModuleDataMap().keySet();

    @Id String id;

    @Indexed(options = @IndexOptions(unique = true))
    long ownerUid;

    @Transient Player player;

    int level;
    int exp;
    int lastUpdatedTime;
    int nextUpdateTime;
    int storedCoin;
    int storedFetterExp;
    List<FurnitureMakeSlotItem> furnitureMakeSlotItemList;
    Set<Integer> completedFurnitureRecipes;
    int nextFurnitureIndex;
    @Transient boolean claimingResource;

    public synchronized List<FurnitureMakeSlotItem> getFurnitureMakeSlotItemList() {
        if (furnitureMakeSlotItemList == null) furnitureMakeSlotItemList = new ArrayList<>();
        return furnitureMakeSlotItemList;
    }

    public Set<Integer> getCompletedFurnitureRecipes() {
        if (completedFurnitureRecipes == null) completedFurnitureRecipes = new HashSet<>();
        return completedFurnitureRecipes;
    }
    ConcurrentHashMap<Integer, HomeSceneItem> sceneMap;
    ConcurrentHashMap<Integer, HomeSceneItem> mainHouseMap;
    Set<Integer> unlockedHomeBgmList;
    int enterHomeOption;
    Map<Integer, Set<Integer>> finishedTalkIdMap;
    Set<Integer> finishedRewardEventIdSet;

    public static GameHome getByUid(Integer uid) {
        var home = DatabaseHelper.getHomeByUid(uid);
        if (home == null) {
            home = GameHome.create(uid);
        }

        home.reassignIfNull();
        home.fixMainHouseIfOld();
        home.syncHomeAvatarCostume();

        return home;
    }

    public static boolean doesHomeExist(int uid) {
        return DatabaseHelper.getHomeByUid(uid) != null;
    }

    public static GameHome create(Integer uid) {
        return GameHome.of()
                .ownerUid(uid)
                .level(1)
                .sceneMap(new ConcurrentHashMap<>())
                .mainHouseMap(new ConcurrentHashMap<>())
                .unlockedHomeBgmList(new HashSet<>())
                .finishedTalkIdMap(new HashMap<>())
                .finishedRewardEventIdSet(new HashSet<>())
                .build();
    }

    // avoid NPE caused by database remover.
    private void reassignIfNull() {
        this.getSceneMap().values().stream()
                .map(HomeSceneItem::getBlockItems)
                .map(Map::values)
                .flatMap(Collection::stream)
                .forEach(HomeBlockItem::reassignIfNull);
    }

    // Data fixer.
    private void fixMainHouseIfOld() {
        if (this.getMainHouseMap() == null) {
            Grasscutter.getLogger()
                    .debug(
                            "Player {}'s main house will be deleted due to GC update! (ps. sorry XD)",
                            this.getPlayer().getUid());
            this.mainHouseMap = new ConcurrentHashMap<>(); // assign.
        }

        this.getSceneMap().values().removeIf(homeSceneItem -> homeSceneItem.getSceneId() > 2200);

        this.save();
    }

    private void syncHomeAvatarCostume() {
        Stream.of(this.sceneMap, this.mainHouseMap)
                .map(ConcurrentHashMap::values)
                .flatMap(Collection::stream)
                .map(HomeSceneItem::getBlockItems)
                .map(Map::values)
                .flatMap(Collection::stream)
                .map(HomeBlockItem::getDeployNPCList)
                .flatMap(Collection::stream)
                .forEach(npc -> npc.setCostumeId(this.getPlayer().getCostumeFrom(npc.getAvatarId())));
    }

    public void save() {
        DatabaseHelper.saveHome(this);
    }

    public HomeSceneItem getHomeSceneItem(int sceneId) {
        if (sceneId >= 2200) {
            return this.getMainHouseItem(this.getPlayer().getCurrentRealmId() + 2000);
        }

        var scene =
                sceneMap.computeIfAbsent(
                        sceneId,
                        e -> {
                            var defaultItem = GameData.getHomeworldDefaultSaveData().get(sceneId);
                            if (defaultItem != null) {
                                Grasscutter.getLogger()
                                        .info("Set player {} home {} to initial setting", ownerUid, sceneId);
                            } else {
                                // Realm res missing bricks account, use default realm data to allow main house
                                defaultItem = GameData.getHomeworldDefaultSaveData().get(2001);
                            }

                            return HomeSceneItem.parseFrom(defaultItem, sceneId);
                        });
        unlockEligibleBlocks(scene);
        return scene;
    }

    public HomeSceneItem getMainHouseItem(int outdoorSceneId) {
        var scene =
                this.getMainHouseMap()
                        .computeIfAbsent(
                                outdoorSceneId,
                                integer -> {
                                    var curHomeSceneItem = this.getHomeSceneItem(outdoorSceneId);
                                    var roomSceneId = curHomeSceneItem.getRoomSceneId();
                                    var defaultItem = GameData.getHomeworldDefaultSaveData().get(roomSceneId);
                                    if (defaultItem == null) {
                                        Grasscutter.getLogger().info("defaultItem == null! returns Liyue style house.");
                                        return HomeSceneItem.parseFrom(
                                                GameData.getHomeworldDefaultSaveData().get(2202), 2202); // Liyue style
                                    }

                                    Grasscutter.getLogger()
                                            .info(
                                                    "Set player {} main house {} to initial setting",
                                                    this.ownerUid,
                                                    roomSceneId);
                                    return HomeSceneItem.parseFrom(defaultItem, roomSceneId);
                                });
        unlockEligibleBlocks(scene);
        return scene;
    }

    /** Block unlocks follow trust rank; old saves only initialized the first outdoor block. */
    public void unlockEligibleBlocks(HomeSceneItem scene) {
        var data = getLevelData();
        int count =
                scene.isRoom()
                        ? Integer.MAX_VALUE
                        : data == null ? 1 : Math.max(1, data.getOutdoorUnlockBlockCount());
        if (scene.getBlockItems() != null)
            scene.getBlockItems().values().stream()
                    .filter(block -> block.getBlockId() > 0 && block.getBlockId() <= count)
                    .forEach(block -> block.setUnlocked(true));
    }

    public void onMainHouseChanged() {
        Grasscutter.getLogger().debug("main house changed!");
        var outdoor = this.getPlayer().getCurrentRealmId() + 2000;
        this.getMainHouseMap().remove(outdoor); // delete main house in current scene.
        this.getMainHouseItem(outdoor); // put new main house with default arrangement.
        this.save();

        this.getPlayer().getCurHomeWorld().getModuleManager().refreshMainHouse();
    }

    public void onOwnerLogin(Player player) {
        this.player = player; // update player pointer. (prevent offline player from sending packet)
        this.fixModuleIdIfInvalid();
        player.getSession().send(new PacketHomeBasicInfoNotify(player, false));
        player.getSession().send(new PacketPlayerHomeCompInfoNotify(player));
        player.getSession().send(new PacketHomeComfortInfoNotify(player));
        player.getSession().send(new PacketFurnitureCurModuleArrangeCountNotify());
        player.getSession().send(new PacketHomeMarkPointNotify(player));
        player.getSession().send(new PacketHomeAvatarTalkFinishInfoNotify(player));
        player.getSession().send(new PacketHomeAllUnlockedBgmIdListNotify(player));
        player.getSession().send(new PacketHomeAvatarRewardEventNotify(player));
        player.getSession().send(new PacketHomeAvatarAllFinishRewardNotify(player));
        checkAccumulatedResources(player);
        player.getSession().send(new PacketHomeResourceNotify(player));
    }

    private void fixModuleIdIfInvalid() {
        if (player.hasSentLoginPackets()) return;

        var world = player.getCurHomeWorld();
        var modules = GameData.getHomeWorldModuleDataMap();
        if (modules.isEmpty()) return; // A resource load failure must not erase unlocks.

        var saved = player.getRealmList();
        var realms = new TreeSet<Integer>();
        if (saved != null) {
            for (var id : saved) {
                if (id != null && modules.containsKey(id.intValue())) realms.add(id);
            }
        }

        // An old player document may retain the selected module but lose realmList.
        // Inspect existing records only: the normal home accessors create default layouts.
        int current = player.getCurrentRealmId();
        if (current > 0 && !realms.contains(current)) {
            boolean missingList = realms.isEmpty();
            for (var module : modules.values()) {
                int id = module.getId();
                int outdoorId = module.getWorldSceneId();
                var outdoor = sceneMap.get(outdoorId);
                if (id <= 0 || outdoor == null || outdoor.getSceneId() != outdoorId) continue;
                // Non-active modules need a saved indoor/outdoor pair. A layout query alone
                // can populate the outdoor cache for an unselected realm.
                var indoor = mainHouseMap.get(outdoorId);
                if (id == current || (missingList && indoor != null && indoor.isRoom())) {
                    realms.add(id);
                }
            }
        }

        if (realms.isEmpty()) return;
        if (!realms.contains(current) || !world.isRealmIdValid()) {
            int replacement = realms.stream()
                    .filter(id -> world.getSceneById(modules.get(id.intValue()).getWorldSceneId()) != null)
                    .findFirst().orElse(0);
            if (replacement == 0) return;
            player.setCurrentRealmId(replacement);
        }
        if (!realms.equals(saved) || current != player.getCurrentRealmId()) {
            player.setRealmList(realms);
            player.save();
            Grasscutter.getLogger().info(
                    "[Home] Restored realms for UID {}: {} (active {})",
                    player.getUid(), realms, player.getCurrentRealmId());
        }
        world.refreshModuleManager();
    }

    public void onPlayerChangedAvatarCostume(Avatar avatar) {
        var world = this.player.getServer().getHomeWorldOrCreate(this.player);
        world.broadcastPacket(
                new PacketHomeAvatarCostumeChangeNotify(avatar.getAvatarId(), avatar.getCostume()));

        this.sceneMap.values().stream()
                .map(HomeSceneItem::getBlockItems)
                .map(Map::values)
                .flatMap(Collection::stream)
                .map(HomeBlockItem::getDeployNPCList)
                .flatMap(Collection::stream)
                .filter(homeNPCItem -> homeNPCItem.getAvatarId() == avatar.getAvatarId())
                .forEach(homeNPCItem -> homeNPCItem.setCostumeId(avatar.getCostume()));

        this.save();

        world.getPlayers().forEach(player -> player.sendPacket(new PacketHomeMarkPointNotify(player)));
    }

    // Tell the client the reward is claimed or realm unlocked
    public void onClaimReward(Player player) {
        player.getSession().send(new PacketPlayerHomeCompInfoNotify(player));
    }

    public Player getPlayer() {
        if (this.player == null)
            this.player = Grasscutter.getGameServer().getPlayerByUid((int) this.ownerUid, true);
        return this.player;
    }

    public HomeWorldLevelData getLevelData() {
        return GameData.getHomeWorldLevelDataMap().get(level);
    }

    public Set<Integer> onTalkedWithAvatar(int avatarId, int talkId) {
        if (this.finishedTalkIdMap == null) {
            this.finishedTalkIdMap = new HashMap<>();
        }

        this.finishedTalkIdMap.computeIfAbsent(avatarId, HashSet::new).add(talkId);
        this.save();

        return this.finishedTalkIdMap.get(avatarId);
    }

    public List<HomeAvatarTalkFinishInfo> toAvatarTalkFinishInfoProto() {
        if (this.finishedTalkIdMap == null) {
            this.finishedTalkIdMap = new HashMap<>();
        }

        return this.finishedTalkIdMap.entrySet().stream()
                .map(
                        e -> {
                            return HomeAvatarTalkFinishInfo.newBuilder()
                                    .setAvatarId(e.getKey())
                                    .addAllFinishTalkIdList(e.getValue())
                                    .build();
                        })
                .toList();
    }

    public boolean onClaimAvatarRewards(int eventId) {
        if (this.finishedRewardEventIdSet == null) {
            this.finishedRewardEventIdSet = new HashSet<>();
        }

        var success = this.finishedRewardEventIdSet.add(eventId);
        this.save();
        return success;
    }

    public boolean isRewardEventFinished(int eventId) {
        return this.finishedRewardEventIdSet != null && this.finishedRewardEventIdSet.contains(eventId);
    }

    public boolean addUnlockedHomeBgm(int homeBgmId) {
        if (!getUnlockedHomeBgmList().add(homeBgmId)) return false;

        var player = this.getPlayer();
        player.sendPacket(new PacketHomeNewUnlockedBgmIdListNotify(homeBgmId));
        player.sendPacket(new PacketHomeAllUnlockedBgmIdListNotify(player));
        save();
        return true;
    }

    public Set<Integer> getUnlockedHomeBgmList() {
        if (this.unlockedHomeBgmList == null) {
            this.unlockedHomeBgmList = new HashSet<>();
        }

        if (this.unlockedHomeBgmList.addAll(getDefaultUnlockedHomeBgmIds())) {
            save();
        }

        return this.unlockedHomeBgmList;
    }

    private Set<Integer> getDefaultUnlockedHomeBgmIds() {
        return GameData.getHomeWorldBgmDataMap().int2ObjectEntrySet().stream()
                .filter(e -> e.getValue().isDefaultUnlock())
                .map(Int2ObjectMap.Entry::getIntKey)
                .collect(Collectors.toUnmodifiableSet());
    }

    public void addExp(Player player, int count) {
        if (count <= 0 || getExpRequired(level) <= 0) return;
        exp += count;
        while (getExpRequired(level) > 0 && exp >= getExpRequired(level)) {
            exp -= getExpRequired(level);
            level++;
        }
        // A visiting player can have a different home world selected.
        var world = player.getCurHomeWorld();
        if (world != null && world.getHost() == player && player.getCurrentRealmId() > 0)
            player.sendPacket(new PacketHomeBasicInfoNotify(player, false));
    }

    private synchronized void checkAccumulatedResources(Player player) {
        int clientTime = (int) ZonedDateTime.now().toEpochSecond();
        int owedRewards = 0;

        // Don't owe if previous update hasn't passed
        if (nextUpdateTime > clientTime) {
            return;
        }

        if (nextUpdateTime <= 0) {
            // A new home has no previous hourly deadline. Do not accrue from the Unix epoch.
            lastUpdatedTime = clientTime;
            nextUpdateTime = (int) ZonedDateTime.now().plusHours(1).truncatedTo(ChronoUnit.HOURS).toEpochSecond();
            save();
            return;
        }

        // Calculate number of owed rewards
        owedRewards = 1 + ((clientTime - nextUpdateTime) / 3600);

        // Ensure next update is at top of the hour
        nextUpdateTime =
                (int) ZonedDateTime.now().plusHours(1).truncatedTo(ChronoUnit.HOURS).toEpochSecond();

        // Get resources
        var hourlyResources = getComfortResources(player);
        var owedCoin = hourlyResources.get(0) * owedRewards;
        var owedFetter = hourlyResources.get(1) * owedRewards;

        // Update stored amounts
        storeResources(player, owedCoin, owedFetter);
    }

    private boolean canCollect(Player owner) {
        return !claimingResource && ownerUid == owner.getUid() && getLevelData() != null;
    }

    public synchronized Retcode takeHomeCoin(Player owner) {
        if (!canCollect(owner) || storedCoin <= 0) return Retcode.RET_FAIL;
        claimingResource = true;
        try {
            synchronized (owner.getInventory()) {
                if ((long) owner.getHomeCoin() + storedCoin > Integer.MAX_VALUE)
                    return Retcode.RET_ITEM_EXCEED_LIMIT;
                if (!owner.setHomeCoin(owner.getHomeCoin() + storedCoin)) return Retcode.RET_FAIL;
                storedCoin = 0;
                owner.save();
                save();
                return Retcode.RET_SUCC;
            }
        } finally {
            claimingResource = false;
        }
    }

    private static void collectGuests(HomeSceneItem scene, Set<Integer> guests) {
        if (scene == null || scene.getBlockItems() == null) return;
        for (var block : scene.getBlockItems().values()) {
            if (block == null || block.getDeployNPCList() == null) continue;
            for (var npc : block.getDeployNPCList())
                if (npc != null && npc.getAvatarId() > 0) guests.add(npc.getAvatarId());
        }
    }

    public synchronized Retcode takeHomeFetter(Player owner) {
        if (!canCollect(owner) || storedFetterExp <= 0 || owner.getCurrentRealmId() <= 0)
            return Retcode.RET_FAIL;
        int realm = owner.getCurrentRealmId() + 2000;
        var guests = new LinkedHashSet<Integer>();
        collectGuests(sceneMap == null ? null : sceneMap.get(realm), guests);
        collectGuests(mainHouseMap == null ? null : mainHouseMap.get(realm), guests);
        var avatars = guests.stream().map(id -> owner.getAvatars().getAvatarById(id))
                .filter(Objects::nonNull).filter(avatar -> avatar.getFetterLevel() < 10).toList();
        if (avatars.isEmpty()) return Retcode.RET_FAIL;
        if (avatars.stream().anyMatch(avatar ->
                GameData.getAvatarFetterLevelExpRequired(avatar.getFetterLevel()) <= 0))
            return Retcode.RET_SVR_ERROR;
        claimingResource = true;
        try {
            for (var avatar : avatars)
                owner.getServer().getInventorySystem().upgradeAvatarFetterLevel(owner, avatar, storedFetterExp);
            storedFetterExp = 0;
            save();
            return Retcode.RET_SUCC;
        } finally {
            claimingResource = false;
        }
    }

    public synchronized void updateHourlyResources(Player player) {
        int clientTime = (int) ZonedDateTime.now().toEpochSecond();

        // Check if resources can update
        if (nextUpdateTime > clientTime) {
            return;
        }

        // If no update has occurred before
        if (lastUpdatedTime == 0) {
            lastUpdatedTime = clientTime;
        }

        // Update stored resources
        storeResources(player, 0, 0);
        lastUpdatedTime = clientTime;
        nextUpdateTime =
                (int) ZonedDateTime.now().plusHours(1).truncatedTo(ChronoUnit.HOURS).toEpochSecond();
        save();

        // Send packet
        player.getSession().send(new PacketHomeResourceNotify(player));
    }

    public synchronized void storeResources(Player player, int owedCoin, int owedFetter) {
        // Get max values
        var maxCoin = getMaxCoin(level);
        var maxFetter = getMaxFetter(level);
        int newCoin = 0;
        int newFetter = 0;

        // Check if resources are already max
        if (storedCoin >= maxCoin && storedFetterExp >= maxFetter) {
            return;
        }

        // Get resources
        var hourlyResources = getComfortResources(player);

        // Update home coin
        if (storedCoin < maxCoin) {
            // Check if owed or hourly
            if (owedCoin == 0) {
                newCoin = storedCoin + hourlyResources.get(0);
            } else {
                newCoin = storedCoin + owedCoin;
            }
            // Ensure max is not exceeded
            storedCoin = Math.min(maxCoin, newCoin);
        }

        // Update fetter exp
        if (storedFetterExp < maxFetter) {
            // Check if owed or hourly
            if (owedFetter == 0) {
                newFetter = storedFetterExp + hourlyResources.get(1);
            } else {
                newFetter = storedFetterExp + owedFetter;
            }
            // Ensure max is not exceeded
            storedFetterExp = Math.min(maxFetter, newFetter);
        }

        save();
    }

    public List<Integer> getComfortResources(Player player) {
        List<Integer> allHomesComfort = new ArrayList<>();
        int highestComfort = 0;
        // Use HomeComfortInfoNotify data since comfort value isn't stored
        if (player.getRealmList() == null || player.getRealmList().isEmpty()) {
            return List.of(0, 0);
        }

        // Calculate comfort value for each home
        for (int moduleId : player.getRealmList()) {
            var homeScene = player.getHome().getHomeSceneItem(moduleId + 2000);
            if (homeScene != null) allHomesComfort.add(homeScene.calComfort());
        }

        // Get highest comfort value
        highestComfort = allHomesComfort.stream().mapToInt(Integer::intValue).max().orElse(0);

        // Determine hourly resources
        if (highestComfort >= 20000) {
            return List.of(30, 5);
        } else if (highestComfort >= 15000) {
            return List.of(28, 5);
        } else if (highestComfort >= 12000) {
            return List.of(26, 5);
        } else if (highestComfort >= 10000) {
            return List.of(24, 4);
        } else if (highestComfort >= 8000) {
            return List.of(22, 4);
        } else if (highestComfort >= 6000) {
            return List.of(20, 4);
        } else if (highestComfort >= 4500) {
            return List.of(16, 3);
        } else if (highestComfort >= 3000) {
            return List.of(12, 3);
        } else if (highestComfort >= 2000) {
            return List.of(8, 2);
        } else return List.of(4, 2);
    }

    private int getExpRequired(int level) {
        HomeWorldLevelData levelData = GameData.getHomeWorldLevelDataMap().get(level);
        return levelData != null ? levelData.getExp() : 0;
    }

    public int getMaxCoin(int level) {
        var levelData = GameData.getHomeWorldLevelDataMap().get(level);
        return levelData != null ? levelData.getHomeCoinStoreLimit() : 0;
    }

    public int getMaxFetter(int level) {
        var levelData = GameData.getHomeWorldLevelDataMap().get(level);
        return levelData != null ? levelData.getHomeFetterExpStoreLimit() : 0;
    }
}
