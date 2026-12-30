package emu.grasscutter.game.entity.gadget;

import emu.grasscutter.data.GameData;
import emu.grasscutter.game.entity.*;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.game.props.MonsterType;
import emu.grasscutter.game.world.Position;
import emu.grasscutter.net.proto.FishPoolInfoOuterClass.FishPoolInfo;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.InteractTypeOuterClass.InteractType;
import emu.grasscutter.net.proto.SceneGadgetInfoOuterClass.SceneGadgetInfo;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.server.packet.send.PacketGadgetInteractRsp;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class GadgetFishPool extends GadgetContent {
    private final FishPoolInfo info;
    private final FishingData48.Stock stock;
    private Boolean daytime;

    private GadgetFishPool(EntityGadget gadget, FishingData48.Stock stock) {
        super(gadget);
        var meta = gadget.getMetaGadget();
        this.stock = stock;
        info =
                FishPoolInfo.newBuilder()
                        .setPoolId(meta.fishing_id)
                        .addAllFishAreaList(meta.fishing_areas)
                        .build();
    }

    public static GadgetFishPool create(EntityGadget gadget) {
        var meta = gadget.getMetaGadget();
        if (meta == null || meta.fishing_id <= 0 || meta.fishing_areas.isEmpty()) return null;
        var stock = FishingData48.stock(meta.fishing_id);
        return stock == null ? null : new GadgetFishPool(gadget, stock);
    }

    public int getPoolId() {
        return info.getPoolId();
    }

    @Override
    public void onBuildProto(SceneGadgetInfo.Builder gadgetInfo) {
        gadgetInfo.setFishPoolInfo(info);
    }

    public boolean canUse(Player player) {
        var gadget = getGadget();
        return player.getScene() == gadget.getScene()
                && gadget.getScene().getEntities().get(gadget.getId()) == gadget
                && gadget.isInteractEnabled()
                && player.getOpenStates().getOrDefault(1410, 0) != 0
                && inRange(player.getPosition());
    }

    public boolean inRange(Position position) {
        return position != null && position.computeDistance(getGadget().getPosition()) <= 32;
    }

    // The UI uses the entity ID. Some scripts pass the configured pool ID instead.
    public static GadgetFishPool find(Player player, int id) {
        if (id <= 0 || player.getScene() == null) return null;
        for (var entity : player.getScene().getEntities().values()) {
            if (entity instanceof EntityGadget gadget
                    && gadget.getContent() instanceof GadgetFishPool pool
                    && (gadget.getId() == id || pool.getPoolId() == id)
                    && pool.canUse(player)) return pool;
        }
        return null;
    }

    @Override
    public boolean onInteract(Player player, GadgetInteractReq req) {
        player.sendPacket(
                player.getTeamManager().getFishing().prepare(this)
                        ? new PacketGadgetInteractRsp(
                                getGadget(), InteractType.INTERACT_TYPE_UI_INTERACT, req.getOpType())
                        : new PacketGadgetInteractRsp());
        return false;
    }

    /**
     * Spawn after the parent has been sent. A group unload removes its children through EntityGadget.
     */
    public void updateFish() {
        var pool = getGadget();
        var scene = pool.getScene();
        int hour = pool.getWorld().getGameTimeHours();
        boolean day = hour >= 6 && hour < 18;
        if (daytime != null
                && daytime == day
                && pool.getChildren().size() == stock.count
                && pool.getChildren().stream().allMatch(scene::isInScene)) return;

        synchronized (scene) {
            if (!scene.isInScene(pool)) return;
            var weights = day ? stock.day : stock.night;
            var available = new LinkedHashMap<Integer, Integer>();
            weights.forEach(
                    (fishId, weight) -> {
                        var data = GameData.getMonsterDataMap().get(FishingData48.monster(fishId));
                        if (data != null && data.getType() == MonsterType.MONSTER_FISH && weight > 0)
                            available.put(fishId, weight);
                    });
            if (available.isEmpty()) return;

            var random = ThreadLocalRandom.current();
            var fish = new ArrayList<GameEntity>();
            var origin = pool.getPosition();
            double phase = random.nextDouble(2 * Math.PI);
            for (int i = 0; i < stock.count; i++) {
                int id = choose(available, random);
                var monster = GameData.getMonsterDataMap().get(FishingData48.monster(id));
                double angle = phase + i * 2 * Math.PI / stock.count;
                double radius = random.nextDouble(0.8, 2.1);
                var pos =
                        new Position(
                                origin.getX() + (float) (radius * Math.cos(angle)),
                                origin.getY(),
                                origin.getZ() + (float) (radius * Math.sin(angle)));
                fish.add(new EntityFish(pool, monster, id, pos, random.nextFloat() * 360));
            }
            var children = pool.getChildren();
            if (!children.isEmpty()) {
                scene.removeEntities(children, VisionType.VISION_TYPE_REMOVE);
                children.clear();
            }
            children.addAll(fish);
            scene.addEntities(
                    fish,
                    daytime == null ? VisionType.VISION_TYPE_BORN : VisionType.VISION_TYPE_FISH_REFRESH);
            daytime = day;
        }
    }

    private static int choose(Map<Integer, Integer> weights, ThreadLocalRandom random) {
        int roll = random.nextInt(weights.values().stream().mapToInt(Integer::intValue).sum());
        for (var entry : weights.entrySet()) {
            roll -= entry.getValue();
            if (roll < 0) return entry.getKey();
        }
        throw new IllegalStateException("Invalid fishing stock");
    }
}
