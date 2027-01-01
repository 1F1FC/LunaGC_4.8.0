package emu.grasscutter.net.proto48;

import com.google.protobuf.ByteString;
import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.game.player.RedPointRecord;
import emu.grasscutter.net.packet.BasePacket;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Optional;

/** Native 4.8 red point records and the inventory client's separate new-GUID set. */
public final class RedPointMessages48 extends BasePacket {
    public static final int UPDATE = 26004; // FBCOPGGPBPO
    private static final int SNAPSHOT = 26291; // OEANEMKLMKJ
    private static final int REMOVE_BAG_NEW = 25220; // MDIDKEAIOKN

    private RedPointMessages48(int opcode, UnknownFieldSet.Builder data) {
        super(opcode);
        setData(data.build().toByteArray());
    }

    static int opcode(String name) {
        return switch (name) {
            case "UpdateRedPointRecordNotify" -> UPDATE;
            case "RedPointRecordNotify" -> SNAPSHOT;
            case "RemoveBagNewItemNotify" -> REMOVE_BAG_NEW;
            default -> 0;
        };
    }

    /** Send even an empty snapshot. It starts the client's one-time local record migration. */
    public static RedPointMessages48 snapshot(RedPointRecord record) {
        var data = UnknownFieldSet.newBuilder();
        if (!record.version().isEmpty()) {
            data.mergeLengthDelimitedField(5, ByteString.copyFromUtf8(record.version()));
        }
        if (!record.words().isEmpty()) {
            int last = Collections.max(record.words().keySet());
            int[] words = new int[last + 1];
            record.words().forEach((index, value) -> words[index] = value);
            data.mergeLengthDelimitedField(8, packed(words));
        }
        return new RedPointMessages48(SNAPSHOT, data);
    }

    public static Optional<RedPointRecord> parseUpdate(byte[] payload) throws IOException {
        if (payload.length == 0 || payload.length > 64 * 1024) return Optional.empty();
        var in = CodedInputStream.newInstance(payload);
        var changes = new HashMap<Integer, Integer>();
        String version = "";
        for (int tag; (tag = in.readTag()) != 0; ) {
            if (tag == 42) { // map<uint32, uint32> at tag 5
                var entry = CodedInputStream.newInstance(in.readByteArray());
                long index = 0;
                long value = 0;
                for (int field; (field = entry.readTag()) != 0; ) {
                    if (field == 8) index = entry.readUInt64();
                    else if (field == 16) value = entry.readUInt64();
                    else if (field >>> 3 <= 2 || !entry.skipField(field)) return Optional.empty();
                }
                if (index < 0 || index >= RedPointRecord.MAX_WORDS || value >>> 32 != 0) return Optional.empty();
                changes.put((int) index, (int) value);
            } else if (tag == 58) {
                version = in.readStringRequireUtf8();
                if (!version.matches("[a-zA-Z0-9._-]{0,64}")) return Optional.empty();
            } else if (tag >>> 3 == 5 || tag >>> 3 == 7 || !in.skipField(tag)) return Optional.empty();
        }
        if (changes.isEmpty() && version.isEmpty()) return Optional.empty();
        return Optional.of(new RedPointRecord(version, changes));
    }

    public static RedPointMessages48 removeBagNew(int[] guids) {
        return new RedPointMessages48(REMOVE_BAG_NEW, UnknownFieldSet.newBuilder()
                .mergeLengthDelimitedField(7, packed(guids)));
    }

    private static ByteString packed(int[] values) {
        var bytes = ByteString.newOutput();
        var out = CodedOutputStream.newInstance(bytes);
        try {
            for (int value : values) out.writeUInt32NoTag(value);
            out.flush();
            return bytes.toByteString();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot encode red point data", e);
        }
    }
}
