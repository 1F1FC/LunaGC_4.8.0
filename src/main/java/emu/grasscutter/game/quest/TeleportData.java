package emu.grasscutter.game.quest;

import emu.grasscutter.game.world.Position;
import java.util.List;
import lombok.Data;

@Data
public class TeleportData {
    List<TransmitPoint> transmit_points;
    List<TransmitPoint> transmit_points_enter_dungeon;
    List<Npc> npcs;
    List<Gadget> gadgets;

    @Data
    public static class TransmitPoint {
        private int point_id;
        private int dungeon_id;
        private int scene_id;
        private String pos;
    }

    @Data
    public static class Npc {
        private int data_index;
        private int room_id;
        private int scene_id;
        private int id;
        private String alias;
        private String script;
        private String pos;
        private PlatformInfo platformInfo;
    }

    @Data
    public static class PlatformInfo {
        private int sceneId, groupId, configId;
        private Position offsetPos, offsetRot;
    }

    @Data
    public static class Gadget {
        private int id;
        private String pos;
    }
}
