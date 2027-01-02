package emu.grasscutter.server.packet.send;

import emu.grasscutter.game.quest.GameMainQuest;
import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.FinishedParentQuestUpdateNotifyOuterClass.FinishedParentQuestUpdateNotify;
import emu.grasscutter.net.proto.ParentQuestOuterClass.ParentQuest;
import java.util.List;

public class PacketFinishedParentQuestUpdateNotify extends BasePacket {

    public PacketFinishedParentQuestUpdateNotify(GameMainQuest quest) {
        super(PacketOpcodes.FinishedParentQuestUpdateNotify);

        FinishedParentQuestUpdateNotify proto =
                FinishedParentQuestUpdateNotify.newBuilder()
                        .addParentQuestList(quest.toProto(true))
                        .build();

        this.setData(proto);
    }

    PacketFinishedParentQuestUpdateNotify(Iterable<ParentQuest> parents) {
        super(PacketOpcodes.FinishedParentQuestUpdateNotify);
        setData(FinishedParentQuestUpdateNotify.newBuilder().addAllParentQuestList(parents));
    }

    public PacketFinishedParentQuestUpdateNotify(List<GameMainQuest> quests) {
        super(PacketOpcodes.FinishedParentQuestUpdateNotify);

        var proto = FinishedParentQuestUpdateNotify.newBuilder();

        for (GameMainQuest mainQuest : quests) {
            proto.addParentQuestList(mainQuest.toProto(true));
        }
        proto.build();
        this.setData(proto);
    }
}
