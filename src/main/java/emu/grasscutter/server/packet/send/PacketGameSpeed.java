package emu.grasscutter.server.packet.send;

import com.google.protobuf.ByteString;
import emu.grasscutter.net.packet.BasePacket;
import emu.grasscutter.net.packet.PacketOpcodes;
import emu.grasscutter.net.proto.WindSeedType1NotifyOuterClass.WindSeedType1Notify;

/** The 4.8 GameSpeed rule only applies to the packaged time-scale setting. */
public final class PacketGameSpeed extends BasePacket {
    public PacketGameSpeed(double multiplier) {
        super(PacketOpcodes.WindSeedType1Notify);
        setData(
                WindSeedType1Notify.newBuilder()
                        .setPayload(ByteString.copyFrom(GameSpeedScript.forMultiplier(multiplier))));
    }
}
