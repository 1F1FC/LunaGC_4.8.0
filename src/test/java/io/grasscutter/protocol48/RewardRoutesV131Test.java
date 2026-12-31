package io.grasscutter.protocol48;

import static org.junit.jupiter.api.Assertions.*;

import emu.grasscutter.net.packet.PacketHandler;
import emu.grasscutter.net.proto48.Protocol48;
import emu.grasscutter.server.game.GameServerPacketHandler;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Exercise real registration, including conflicts with unrelated handlers. */
class RewardRoutesV131Test {
    private static Int2ObjectMap<?> handlers;

    @BeforeAll
    static void discover() throws Exception {
        var router = new GameServerPacketHandler(PacketHandler.class);
        var field = GameServerPacketHandler.class.getDeclaredField("handlers");
        field.setAccessible(true);
        handlers = (Int2ObjectMap<?>) field.get(router);
    }

    @ParameterizedTest(name = "{0} {1} -> {2}")
    @CsvSource({
        "ActivityTakeAllScoreReward,21540,28885",
        "ActivityTakeScoreReward,22874,1313",
        "ActivityTakeWatcherRewardBatch,9829,7118",
        "ActivityTakeWatcherReward,755,6879",
        "AvatarExpeditionGetReward,28264,27470",
        "AvatarFetterLevelReward,4341,8799",
        "AvatarPromoteGetReward,22936,26776",
        "DailyTaskReward,5590,328",
        "ForgeQueueManipulateAll,22644,23197",
        "ForgeQueueManipulate,819,4254",
        "GCGGrowthLevelTakeReward,2118,9074",
        "GadgetInteract,1214,20442",
        "GetHomeLevelUpReward,6557,28101",
        "GetMailItem,25045,28739",
        "HomeAvatarRewardEventGet,27226,24101",
        "HomeResourceTakeFetterExp,29562,7185",
        "HomeResourceTakeHomeCoin,8654,5433",
        "LevelupCity,8068,1575",
        "PlayerOffering,6790,20130",
        "ReceivedTrialAvatarActivityReward,29904,28619",
        "RedeemLegendaryKey,774,29553",
        "RoleCombatTakeOneoffReward,730,25526",
        "RoleCombatTakeReward,23195,20853",
        "TakeAchievementGoalReward,23289,20203",
        "TakeAchievementReward,24434,4570",
        "TakeBattlePassMissionPoint,27041,22753",
        "TakeBattlePassReward,23280,6389",
        "TakeCompoundOutput,24510,20907",
        "TakeFurnitureMakeAll,1250,2686",
        "TakeFurnitureMake,24009,3118",
        "TakeInvestigationReward,3307,7610",
        "TakeInvestigationTargetReward,27072,8479",
        "TakeOfferingLevelReward,22410,27634",
        "TakePlayerLevelReward,20384,22954",
        "TowerGetFloorStarReward,26219,24133"
    })
    void registeredRewardPair(String operation, int req, int rsp) {
        assertEquals(req, Protocol48.opcode(operation + "Req"));
        assertNotNull(handlers.get(req));
        assertEquals("Handler" + operation + "Req", handlers.get(req).getClass().getSimpleName());
        assertEquals(rsp, Protocol48.opcode(operation + "Rsp"));
    }
}
