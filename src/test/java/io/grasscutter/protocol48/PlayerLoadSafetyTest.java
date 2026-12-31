package io.grasscutter.protocol48;

import static emu.grasscutter.config.Configuration.DATABASE;
import static org.junit.jupiter.api.Assertions.*;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import dev.morphia.Morphia;
import dev.morphia.annotations.Entity;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.database.DatabaseManager;
import emu.grasscutter.game.player.Player;
import java.util.List;
import org.bson.Document;
import org.junit.jupiter.api.Test;

class PlayerLoadSafetyTest {
    @Entity(value = "players", useDiscriminator = false)
    public static class ReadOnlyPlayer extends Player {
        transient int saves;

        @Override
        public void save() {
            saves++;
        }
    }

    @Test
    void decodingPlayerOnlyMigratesCodexInMemory() {
        assertNotNull(Grasscutter.getConfig());
        try (MongoClient client =
                MongoClients.create(
                        "mongodb://127.0.0.1:1/?serverSelectionTimeoutMS=100&connectTimeoutMS=100")) {
            var mapper = Morphia.createDatastore(client, "player_load_safety_test").getMapper();
            mapper.map(ReadOnlyPlayer.class);
            var player =
                    mapper.fromDocument(
                            ReadOnlyPlayer.class,
                            new Document("_id", 3333)
                                    .append("teamManager", new Document())
                                    .append("codex", new Document("unlockedReliquary", List.of(150011))));
            assertTrue(player.getCodex().getUnlockedReliquary().contains(150010));
            assertEquals(0, player.saves, "BSON decoding must never persist a partial player");
        }
    }

    @Test
    void unitTestsCannotInitializeTheConfiguredDatabase() {
        assertTrue(Boolean.getBoolean("grasscutter.test.disableDatabase"));
        assertNotNull(Grasscutter.getConfig());
        var gameUri = DATABASE.game.connectionUri;
        var accountUri = DATABASE.server.connectionUri;
        // Keep the check harmless even when comparing against an older JAR.
        DATABASE.game.connectionUri =
                "mongodb://127.0.0.1:1/?serverSelectionTimeoutMS=100&connectTimeoutMS=100";
        DATABASE.server.connectionUri = DATABASE.game.connectionUri;
        try {
            assertThrows(IllegalStateException.class, DatabaseManager::initialize);
        } finally {
            DATABASE.game.connectionUri = gameUri;
            DATABASE.server.connectionUri = accountUri;
        }
    }
}
