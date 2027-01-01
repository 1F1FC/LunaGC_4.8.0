package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import emu.grasscutter.data.GameData;
import emu.grasscutter.data.excels.HomeWorldModuleData;
import emu.grasscutter.game.home.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.world.Position;
import emu.grasscutter.game.world.World;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.proto.HomeMarkPointNotifyOuterClass.HomeMarkPointNotify;
import emu.grasscutter.net.proto.PlayerHomeCompInfoNotifyOuterClass.PlayerHomeCompInfoNotify;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.scripts.SceneScriptManager;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketHomeMarkPointNotify;
import emu.grasscutter.server.packet.send.PacketPlayerHomeCompInfoNotify;
import emu.grasscutter.utils.JsonUtils;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.*;

class HomeRealmRecoveryTest {
    static class Owner extends Player {
        int saves;

        @Override
        public void save() {
            saves++;
        }
    }

    static class Login extends GameSession {
        BasePacket points;
        BasePacket unlocks;

        Login() { super(null); }

        @Override
        public void send(BasePacket packet) {
            if (packet instanceof PacketHomeMarkPointNotify) points = packet;
            if (packet instanceof PacketPlayerHomeCompInfoNotify) unlocks = packet;
        }
    }

    static class Realm extends HomeWorld {
        HomeScene scene;

        Realm() { super(null, null); }

        @Override
        public HomeScene getSceneById(int id) {
            return id == 2001 || id == 2003 ? scene : null;
        }

        @Override
        public void refreshModuleManager() {}
    }

    private final Map<Integer, HomeWorldModuleData> originalModules =
            new HashMap<>(GameData.getHomeWorldModuleDataMap());
    private Owner owner;
    private SavedHomeV60 home;
    private Login login;

    @BeforeEach
    void setup() throws Exception {
        var table = GameData.getHomeWorldModuleDataMap();
        table.clear();
        for (var row : JsonUtils.loadToList(
                Path.of("resources/ExcelBinOutput/HomeworldModuleExcelConfigData.json"),
                HomeWorldModuleData.class)) {
            table.put(row.getId(), row);
        }

        owner = allocate(Owner.class);
        owner.setUid(3333);
        owner.setCurrentRealmId(3);
        login = allocate(Login.class);
        owner.setSession(login);
        set(owner, Player.class, "nickname", "owner");
        home = new SavedHomeV60();
        home.setNextUpdateTime(Integer.MAX_VALUE);
        home.setSceneMap(new ConcurrentHashMap<>());
        home.setMainHouseMap(new ConcurrentHashMap<>());
        set(owner, Player.class, "home", home);
        var world = allocate(Realm.class);
        world.scene = allocate(HomeScene.class);
        set(world.scene, emu.grasscutter.game.world.Scene.class, "scriptManager",
                allocate(SceneScriptManager.class));
        set(world, World.class, "host", owner);
        set(world, HomeWorld.class, "home", home);
        var manager = allocate(HomeModuleManager.class);
        set(manager, HomeModuleManager.class, "rewardEvents", List.of());
        set(world, HomeWorld.class, "moduleManager", manager);
        owner.setCurHomeWorld(world);
        for (int id : List.of(2000, 2001, 2003, 2005)) {
            home.getSceneMap().put(id, layout(id));
            if (id != 2005) home.getMainHouseMap().put(id, layout(2203));
        }
    }

    @AfterEach
    void restore() {
        GameData.getHomeWorldModuleDataMap().clear();
        GameData.getHomeWorldModuleDataMap().putAll(originalModules);
    }

    private static HomeSceneItem layout(int id) {
        var waypoint = HomeFurnitureItem.of().furnitureId(373501).guid(id * 100000 + 1)
                .spawnPos(new Position(20, 30, 40)).spawnRot(new Position()).build();
        var block = HomeBlockItem.of().blockId(1)
                .persistentFurnitureList(id == 2003 ? List.of(waypoint) : List.of()).build();
        return HomeSceneItem.of().sceneId(id).bornPos(new Position(11, 22, 33))
                .djinnPos(new Position()).blockItems(Map.of(1, block)).build();
    }

    @Test
    void loginRestoresUnlocksBeforeSendingTheActiveRealmsWaypoints() throws Exception {
        var original = home.getSceneMap().get(2003);
        home.onOwnerLogin(owner);
        assertEquals(Set.of(1, 3), owner.getRealmList());
        assertEquals(3, owner.getCurrentRealmId());
        assertSame(original, home.getSceneMap().get(2003));
        assertEquals(1, owner.saves);
        var unlocks = PlayerHomeCompInfoNotify.parseFrom(login.unlocks.getData()).getCompInfo();
        assertEquals(List.of(1, 3), unlocks.getUnlockedModuleIdListList());
        var wire = Protocol48.outbound(login.points);
        assertEquals(23033, wire.getOpcode());
        var marks = HomeMarkPointNotify.parseFrom(Protocol48.inbound("HomeMarkPointNotify", wire.getData()));
        var outdoor = marks.getMarkPointDataListList().stream()
                .filter(scene -> scene.getSceneId() == 2003).findFirst().orElseThrow();
        assertEquals(3, outdoor.getModuleId());
        assertEquals(1, outdoor.getFurnitureListCount());
        assertEquals(200300001, outdoor.getFurnitureList(0).getGuid());
        assertEquals(new Position(20, 30, 40).toProto(), outdoor.getFurnitureList(0).getPos());
        home.onOwnerLogin(owner);
        assertEquals(1, owner.saves);
    }

    @Test
    void emptyListDoesNotUnlockCacheOnlyOrUnknownScenes() {
        owner.setRealmList(Set.of());
        home.onOwnerLogin(owner);
        assertEquals(Set.of(1, 3), owner.getRealmList());
        assertFalse(home.getMainHouseMap().containsKey(2005));
    }

    @Test
    void healthySelectionDoesNotImportOtherCachedRealms() {
        owner.setRealmList(Set.of(3));
        home.onOwnerLogin(owner);
        assertEquals(Set.of(3), owner.getRealmList());
        assertEquals(0, owner.saves);
    }

    @Test
    void partialListKeepsExistingUnlockAndRestoresSelectedRealm() {
        owner.setRealmList(Set.of(1));
        home.onOwnerLogin(owner);
        assertEquals(Set.of(1, 3), owner.getRealmList());
        assertEquals(3, owner.getCurrentRealmId());
    }

    @Test
    void firstTimePlayerStillChoosesARealm() {
        owner.setCurrentRealmId(0);
        home.onOwnerLogin(owner);
        assertNull(owner.getRealmList());
        assertEquals(0, owner.getCurrentRealmId());
        assertEquals(0, owner.saves);
        assertNull(login.points.getData());
    }

    @Test
    void missingModuleTableNeverClearsUnlocks() {
        GameData.getHomeWorldModuleDataMap().clear();
        owner.setRealmList(Set.of(1, 3));
        home.onOwnerLogin(owner);
        assertEquals(Set.of(1, 3), owner.getRealmList());
        assertEquals(0, owner.saves);
    }
}
