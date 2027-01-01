package emu.grasscutter.game.world;

import static emu.grasscutter.game.world.FairyTalesScene48.*;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.activity.FairyTalesToyShelf48;
import emu.grasscutter.game.entity.EntityGadget;
import emu.grasscutter.game.entity.GameEntity;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto.CustomGadgetTreeInfoOuterClass.CustomGadgetTreeInfo;
import emu.grasscutter.net.proto.GadgetInteractReqOuterClass.GadgetInteractReq;
import emu.grasscutter.net.proto.InterOpTypeOuterClass.InterOpType;
import emu.grasscutter.net.proto.InteractTypeOuterClass.InteractType;
import emu.grasscutter.net.proto.SceneEntityInfoOuterClass.SceneEntityInfo;
import emu.grasscutter.net.proto.VisionTypeOuterClass.VisionType;
import emu.grasscutter.net.proto48.ActivityDetails48.GiftBox;
import emu.grasscutter.net.proto48.FairyTalesToyMessages48;
import emu.grasscutter.server.packet.send.PacketGadgetInteractRsp;
import java.util.ArrayList;
import java.util.List;

/** The three capsule machines are far enough apart that only one can be in range in solo play. */
public final class FairyTalesGiftBoxes48 {
    private static final int SPAWN_RANGE = 50;
    private static final int REMOVE_RANGE = 70;
    private final Scene scene;
    private Box box;
    private Shelf shelf;

    FairyTalesGiftBoxes48(Scene scene) {
        this.scene = scene;
    }

    public abstract class Fixture extends EntityGadget {
        final GiftBox area;
        final int schedule;

        private Fixture(GiftBox area, int schedule, int gadget, int config, Position pos, float yaw) {
            super(FairyTalesGiftBoxes48.this.scene, gadget, pos, new Position(0, yaw, 0));
            this.area = area;
            this.schedule = schedule;
            setGroupId(area.groupId());
            setConfigId(config);
            setLockHP(true);
        }

        // Both gadgets open their own client UI. Neither is a pickup.
        @Override
        public void onInteract(Player player, GadgetInteractReq request) {
            synchronized (scene) {
                if (!canUse(player, this) || request.getOpType() == InterOpType.UNRECOGNIZED
                        || request.getGadgetEntityId() != getId()
                        || (request.getGadgetId() != 0 && request.getGadgetId() != getGadgetId())) {
                    player.sendPacket(new PacketGadgetInteractRsp());
                    return;
                }
                player.sendPacket(new PacketGadgetInteractRsp(
                        this, InteractType.INTERACT_TYPE_NONE, request.getOpType()));
            }
        }
    }

    public final class Box extends Fixture {
        private Box(GiftBox area, int schedule) {
            super(area, schedule, area.gadgetId(), area.configId(), area.center(), area.yaw());
        }
    }

    private final class Shelf extends Fixture {
        private volatile CustomGadgetTreeInfo layout;

        private Shelf(GiftBox area, int schedule, Player host) {
            super(area, schedule, area.shelfGadgetId(), area.shelfConfigId(), area.shelfPosition(), area.shelfYaw());
            layout = FairyTalesToyShelf48.load(host, schedule, area.levelId());
        }

        @Override
        public SceneEntityInfo toProto() {
            var entity = super.toProto().toBuilder();
            entity.getGadgetBuilder().setCustomGadgetTreeInfo(layout);
            return entity.build();
        }
    }

    /** The draw request carries an area ID, but no entity ID or schedule. */
    public boolean canDraw(Player player, int areaId, int schedule) {
        synchronized (scene) {
            return box != null && box.area.levelId() == areaId && box.schedule == schedule && canUse(player, box);
        }
    }

    public boolean place(Player player, int entityId, CustomGadgetTreeInfo layout) {
        synchronized (scene) {
            if (shelf == null || shelf.getId() != entityId || !canUse(player, shelf)
                    || !FairyTalesToyShelf48.save(player, shelf.schedule, shelf.area.levelId(), layout)) return false;
            shelf.layout = layout;
            player.sendPacket(FairyTalesToyMessages48.shelfUpdate(entityId, layout.toByteString()));
            return true;
        }
    }

    private boolean canUse(Player player, Fixture target) {
        if ((target != box && target != shelf) || !present(target) || !target.isInteractEnabled()
                || nearby(player) != target.area || player.getActivityManager().getCurrentScheduleId() != target.schedule
                || !(player.getPosition().computeDistance(target.getPosition()) <= 5)) return false;
        var avatar = player.getTeamManager().getCurrentAvatarEntity();
        return avatar != null && avatar.isAlive() && scene.getEntities().get(avatar.getId()) == avatar;
    }

    private boolean present(Fixture target) {
        return target != null && target.isAlive() && scene.getEntities().get(target.getId()) == target;
    }

    private static boolean available(int id) {
        var data = GameData.getGadgetDataMap().get(id);
        return data != null && data.getJsonName() != null && data.isInteractive();
    }

    private GiftBox nearby(Player player) {
        if (!soloHost(scene, player) || !Float.isFinite(player.getPosition().getY())) return null;
        for (var area : player.getActivityManager().getOpenGiftBoxes()) {
            var center = area.center();
            int range = present(box) && box.area == area ? REMOVE_RANGE : SPAWN_RANGE;
            if (!(horizontal(player.getPosition(), center) <= range)) continue;
            if (!available(area.gadgetId()) || !missingGroup(scene, area.groupId())) continue;
            for (var entity : scene.getEntities().values()) {
                if (entity == box || entity == shelf) continue;
                if (entity.getGroupId() == area.groupId()
                        || (entity instanceof EntityGadget gadget && gadget.getGadgetId() == area.gadgetId()
                                && horizontal(gadget.getPosition(), center) <= 10)) return null;
            }
            return area;
        }
        return null;
    }

    private boolean needsShelf(GiftBox area) {
        if (!available(area.shelfGadgetId())) return false;
        var position = area.shelfPosition();
        for (var entity : scene.getEntities().values()) {
            if (entity != shelf && entity instanceof EntityGadget gadget
                    && gadget.getGadgetId() == area.shelfGadgetId()
                    && horizontal(gadget.getPosition(), position) <= 10) return false;
        }
        return true;
    }

    void tick() {
        GiftBox area;
        Box previous;
        int schedule;
        boolean withShelf;
        Player host;
        synchronized (scene) {
            host = scene.getHost();
            area = nearby(host);
            if (area == null) {
                clear();
                return;
            }
            previous = box;
            schedule = host.getActivityManager().getCurrentScheduleId();
            withShelf = needsShelf(area);
            if (present(box) && box.area == area && box.schedule == schedule
                    && (withShelf ? present(shelf) : shelf == null)) return;
        }

        // World allocates entity IDs. Logout locks World before Scene, so allocate outside Scene.
        // Fixed world transforms keep both props in place even when the player is on another floor.
        var candidate = new Box(area, schedule);
        var stand = withShelf ? new Shelf(area, schedule, host) : null;
        synchronized (scene) {
            if (box != previous || nearby(host) != area || withShelf != needsShelf(area)
                    || schedule != host.getActivityManager().getCurrentScheduleId()) return;
            clear();
            box = candidate;
            shelf = stand;
            scene.addEntities(shelf == null ? List.of(box) : List.of(box, shelf));
            Grasscutter.getLogger().info(
                    "[FairyTalesGiftBox] spawned area={} group={} gadget={} entity={} pos={} shelf={} shelfPos={}",
                    area.levelId(), area.groupId(), area.gadgetId(), box.getId(), box.getPosition(),
                    shelf == null ? 0 : shelf.getGadgetId(), shelf == null ? null : shelf.getPosition());
        }
    }

    // Called with the scene lock, including transfers and logout.
    void clear() {
        if (box == null && shelf == null) return;
        var old = new ArrayList<GameEntity>(2);
        if (box != null && scene.getEntities().get(box.getId()) == box) old.add(box);
        if (shelf != null && scene.getEntities().get(shelf.getId()) == shelf) old.add(shelf);
        box = null;
        shelf = null;
        scene.removeEntities(old, VisionType.VISION_TYPE_REMOVE);
    }
}
