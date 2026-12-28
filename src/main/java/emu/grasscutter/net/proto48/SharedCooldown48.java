package emu.grasscutter.net.proto48;

import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.net.packet.BasePacket;

/** 4.8 GLKJOAIKOGP uses a queue per group, unlike the bundled legacy AllShareCDDataNotify. */
public final class SharedCooldown48 extends BasePacket {
    public static final int OPCODE = 6587;

    public SharedCooldown48(int groupId, long expiresAtMs) {
        super(OPCODE);
        // KBCAGNLLHKL: index 0 (default) uses the group's first duration. Tag 10 is the
        // absolute expiry in milliseconds. A timed entry lets the native expiry callback run.
        var expiry = UnknownFieldSet.Field.newBuilder().addVarint(expiresAtMs).build();
        var entry = UnknownFieldSet.newBuilder().addField(10, expiry).build();
        var queue =
                UnknownFieldSet.newBuilder().mergeLengthDelimitedField(13, entry.toByteString()).build();
        var group =
                UnknownFieldSet.newBuilder()
                        .mergeVarintField(1, groupId)
                        .mergeLengthDelimitedField(2, queue.toByteString())
                        .build();
        // Leave tag 7 false. Setting it would clear all the player's other shared cooldowns.
        setData(
                UnknownFieldSet.newBuilder()
                        .mergeLengthDelimitedField(2, group.toByteString())
                        .build()
                        .toByteArray());
    }
}
