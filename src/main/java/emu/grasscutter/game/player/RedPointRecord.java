package emu.grasscutter.game.player;

import static com.mongodb.client.model.Filters.eq;

import com.mongodb.client.model.UpdateOptions;
import emu.grasscutter.database.DatabaseManager;
import java.util.HashMap;
import java.util.Map;
import org.bson.Document;

/** 4.8 stores 32 flags per word. Each upload can contain just the words that changed. */
public record RedPointRecord(String version, Map<Integer, Integer> words) {
    public static final String COLLECTION = "redPointRecords";
    // Even with a five-byte varint in every slot the snapshot fits in a 32 KiB frame.
    public static final int MAX_WORDS = 4096;

    public RedPointRecord {
        words = Map.copyOf(words);
    }

    public static RedPointRecord load(int uid) {
        var saved = DatabaseManager.getGameDatabase().getCollection(COLLECTION).find(eq("_id", uid)).first();
        if (saved == null) return new RedPointRecord("", Map.of());

        var words = new HashMap<Integer, Integer>();
        var stored = saved.get("words", new Document());
        stored.forEach((key, value) -> words.put(Integer.parseInt(key), (Integer) value));
        return new RedPointRecord(saved.get("version", ""), words);
    }

    // Write only changed fields, including explicit zeroes. A concurrent version-only
    // update or an asynchronous whole-player save cannot undo a dismissal.
    public void saveChanges(int uid) {
        if (version.isEmpty() && words.isEmpty()) return;
        var fields = new Document();
        if (!version.isEmpty()) fields.put("version", version);
        words.forEach((index, value) -> fields.put("words." + index, value));
        DatabaseManager.getGameDatabase().getCollection(COLLECTION)
                .updateOne(eq("_id", uid), new Document("$set", fields), new UpdateOptions().upsert(true));
    }
}
