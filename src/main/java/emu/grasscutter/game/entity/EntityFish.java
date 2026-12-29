package emu.grasscutter.game.entity;

import emu.grasscutter.data.excels.monster.MonsterData;
import emu.grasscutter.game.props.ElementType;
import emu.grasscutter.game.world.Position;
import emu.grasscutter.net.proto.SceneEntityInfoOuterClass.SceneEntityInfo;
import emu.grasscutter.net.proto.SceneFishInfoOuterClass.SceneFishInfo;

/** The pool owns the fish. It is not a scripted combat encounter or an animal pickup. */
public final class EntityFish extends EntityMonster {
    private final EntityGadget pool;
    private final int fishId;

    public EntityFish(
            EntityGadget pool, MonsterData monster, int fishId, Position pos, float heading) {
        super(pool.getScene(), monster, pos, new Position(0, heading, 0), 1);
        this.pool = pool;
        this.fishId = fishId;
        setPoseId(1);
    }

    @Override
    public void onTick(int sceneTime) {
        // Pool removal owns cleanup. Never emit EVENT_ANY_MONSTER_LIVE for a fishing child.
    }

    @Override
    public void damage(float amount, int killerId, ElementType element) {
        // Only the fishing mechanic can remove fish, not weapon hits or elemental reactions.
    }

    @Override
    public SceneEntityInfo toProto() {
        var entity = super.toProto().toBuilder();
        entity
                .getMonsterBuilder()
                .setFishInfo(
                        SceneFishInfo.newBuilder()
                                .setFishId(fishId)
                                .setFishPoolEntityId(pool.getId())
                                .setFishPoolGadgetId(pool.getGadgetId())
                                .setFishPoolPos(pool.getPosition().toProto()));
        return entity.build();
    }
}
