package emu.grasscutter.game.drop;

import java.util.function.IntUnaryOperator;

/**
 * Missing statue tables in the 4.8 server pack. Each family has four difficulty suffixes. Reuse the
 * corresponding 4.8 Sumeru rolls, substituting only the final inventory IDs. The virtual rewards,
 * amounts, weights, piece slots and initial affix counts stay intact.
 */
record DailyDungeonDrops(int tableId, IntUnaryOperator itemId) {
    static DailyDungeonDrops forMissingTable(int id) {
        int tier = id % 10000;
        int family = id / 10000;
        int rotation = family / 10 % 10 - 1;
        return switch (family) {
                // 4430-4433 use 104329..104331. Each rotation has three book grades.
            case 8215, 8225, 8235 -> materials(82140000 + tier, 104329, 104338 + 3 * rotation, 3);
            case 8216, 8226, 8236 -> materials(82140000 + tier, 104329, 104347 + 3 * rotation, 3);
                // 4370-4373 use 114037..114040. Each rotation has four weapon grades.
            case 8315, 8325, 8335 -> materials(83140000 + tier, 114037, 114049 + 4 * rotation, 4);
            case 8316, 8326, 8336 -> materials(83140000 + tier, 114037, 114061 + 4 * rotation, 4);
                // The four item families are the two 3/4-star and two 4/5-star sets.
                // Values are the item prefixes from ReliquaryExcelConfigData, not set IDs.
            case 8524 -> artifacts(tier, 51, 52, 27, 28); // 5060-5063
            case 8534 -> artifacts(tier, 56, 62, 29, 30); // 5064-5067
            case 8515 -> artifacts(tier, 51, 53, 31, 32); // 4480-4483
            case 8525 -> artifacts(tier, 54, 56, 33, 34); // 4484-4487
            case 8535 -> artifacts(tier, 52, 62, 35, 36); // 4510-4513
            case 8516 -> artifacts(tier, 51, 58, 37, 38); // 5018-5021
            default -> null;
        };
    }

    private static DailyDungeonDrops materials(int table, int first, int target, int grades) {
        return new DailyDungeonDrops(
                table, id -> id >= first && id < first + grades ? target + (id - first) : id);
    }

    private static DailyDungeonDrops artifacts(
            int tier, int commonA, int commonB, int rareA, int rareB) {
        // 5050-5053 use sets 10004, 10008, 15025, 15026. Last three digits encode
        // rarity, equipment slot and number of substats in all these item families.
        return new DailyDungeonDrops(
                85140000 + tier,
                id -> {
                    int prefix =
                            switch (id / 1000) {
                                case 54 -> commonA;
                                case 58 -> commonB;
                                case 20 -> rareA;
                                case 21 -> rareB;
                                default -> id / 1000;
                            };
                    return prefix * 1000 + id % 1000;
                });
    }
}
