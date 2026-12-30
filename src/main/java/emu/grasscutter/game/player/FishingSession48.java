package emu.grasscutter.game.player;

import emu.grasscutter.GameConstants;
import emu.grasscutter.game.avatar.Avatar;
import emu.grasscutter.game.entity.EntityAvatar;
import emu.grasscutter.game.entity.gadget.GadgetFishPool;
import emu.grasscutter.game.world.*;
import emu.grasscutter.net.proto.AbilityControlBlockOuterClass.AbilityControlBlock;
import emu.grasscutter.net.proto.AbilityEmbryoOuterClass.AbilityEmbryo;
import emu.grasscutter.net.proto.MotionStateOuterClass.MotionState;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.event.entity.EntityCreationEvent;
import emu.grasscutter.server.event.player.PlayerSwitchAvatarEvent;
import emu.grasscutter.server.packet.send.*;
import emu.grasscutter.utils.Utils;
import java.util.List;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;

/**
 * A fishing visit changes scene entities only. Never edit saved parties or borrow the tower team.
 */
public final class FishingSession48 {
    // Dynamic avatar entries from 4.8 ConfigAbility_Fishing. The rod, cork and cast
    // projectile have their own entities. Only the recovery modifier belongs to the team.
    private static final List<String> AVATAR_ABILITIES =
            List.of(
                    "Avatar_Common_Fishing",
                    "Avatar_Common_Fishing_Cast",
                    "Avatar_Common_Fishing_CreateAnchor",
                    "Avatar_Common_Fishing_SelectBait",
                    "Avatar_Common_Fishing_Waiting",
                    "Avatar_Common_Fishing_Delay",
                    "Avatar_Common_Fishing_Battle",
                    "Avatar_Common_Fishing_QteSuccess",
                    "Avatar_Common_Fishing_QteFail",
                    "Avatar_Common_Fishing_RequestQuit",
                    "Avatar_Common_Fishing_Quit",
                    "Avatar_Common_FishingRod_Manager",
                    "Avatar_Common_FishingLine_Manager");

    private final TeamManager team;
    private volatile Visit visit;

    // Ability blocks can be rebuilt without the team lock, e.g. on a scene team refresh.
    @RequiredArgsConstructor
    private static final class Visit {
        final GadgetFishPool pool;
        final EntityAvatar previous;
        final EntityAvatar traveler;
        final boolean temporary;
        final long openedAt = System.nanoTime();
        boolean entered;
        volatile boolean started;
    }

    FishingSession48(TeamManager team) {
        this.team = team;
    }

    // The dialog starts loading the fishing animation as soon as it opens.
    // Replace the actor before GadgetInteractRsp, and tolerate a direct EnterFishingReq.
    public boolean prepare(GadgetFishPool pool) {
        synchronized (team) {
            var player = team.getPlayer();
            if (pool == null || !pool.canUse(player)) return false;
            var active = visit;
            if (active != null) {
                if (active.pool == pool && valid(active)) return true;
                exit();
            }

            var current = team.getCurrentAvatarEntity();
            if (current == null || !current.isAlive() || !team.isSpawned()) return false;
            var main = player.getAvatars().getAvatarById(player.getMainCharacterId());
            if (main == null || !main.isMainCharacter()) return false;
            var traveler = main.getAsEntity();
            boolean temporary = traveler == null;
            if (temporary) {
                if (main.getWeapon() == null) return false;
                traveler =
                        EntityCreationEvent.call(
                                EntityAvatar.class,
                                new Class<?>[] {Scene.class, Avatar.class},
                                new Object[] {player.getScene(), main});
            }
            if (traveler == null || !traveler.isAlive()) return false;

            if (temporary) {
                var event = new PlayerSwitchAvatarEvent(player, current.getAvatar(), main);
                if (!event.call() || event.getNewAvatar() != main) return false;
                replaceSlot(current, traveler);
            } else if (traveler != current) {
                team.changeAvatar(main.getGuid());
                if (team.getCurrentAvatarEntity() != traveler) return false;
            }
            visit = new Visit(pool, current, traveler, temporary);
            return true;
        }
    }

    public boolean enter(GadgetFishPool pool) {
        synchronized (team) {
            if (!prepare(pool)) {
                exit();
                return false;
            }
            var active = visit;
            if (active == null) return false;
            active.entered = true;
            return true;
        }
    }

    public boolean start(GadgetFishPool pool) {
        synchronized (team) {
            // A client already controlling the Traveler can resume without reopening the dialog.
            if (visit == null) {
                var current = team.getCurrentAvatarEntity();
                if (current == null
                        || current.getEntityTypeId() != team.getPlayer().getMainCharacterId()
                        || !prepare(pool)) return false;
            }
            var active = visit;
            if (active == null || active.pool != pool || !valid(active)) {
                exit();
                return false;
            }
            if (!active.started) {
                // Install the skill switches before the client handles StartFishingRsp.
                active.started = true;
                team.syncTeamAbilities();
                team.getPlayer().sendPacket(new PacketAbilityChangeNotify(active.traveler));
            }
            return true;
        }
    }

    public void addAvatarAbilities(EntityAvatar avatar, AbilityControlBlock.Builder block) {
        var active = visit;
        if (active == null || !active.started || active.traveler != avatar) return;
        for (var name : AVATAR_ABILITIES) addAbility(block, name);
    }

    void addTeamAbility(AbilityControlBlock.Builder block) {
        var active = visit;
        if (active != null && active.started) addAbility(block, "Avatar_Common_Fishing_OnTeam");
    }

    private static void addAbility(AbilityControlBlock.Builder block, String name) {
        int hash = Utils.abilityHash(name);
        for (var existing : block.getAbilityEmbryoListList()) {
            if (existing.getAbilityNameHash() == hash) return;
        }
        block.addAbilityEmbryoList(
                AbilityEmbryo.newBuilder()
                        .setAbilityId(block.getAbilityEmbryoListCount() + 1)
                        .setAbilityNameHash(hash)
                        .setAbilityOverrideNameHash(GameConstants.DEFAULT_ABILITY_NAME));
    }

    public Retcode cast(Position target) {
        synchronized (team) {
            var active = visit;
            if (active == null || !active.started) return Retcode.RET_NOT_IN_FISHING;
            if (!valid(active)) {
                exit();
                return Retcode.RET_FISH_STATE_ERROR;
            }
            if (!active.pool.inRange(target)) return Retcode.RET_FISHING_MAX_DISTANCE;
            return Retcode.RET_SUCC;
        }
    }

    private boolean valid(Visit active) {
        var player = team.getPlayer();
        return team.getCurrentAvatarEntity() == active.traveler
                && active.traveler.isAlive()
                && active.pool.canUse(player)
                && active.traveler.getScene().isInScene(active.traveler);
    }

    public void tick() {
        if (visit == null) return;
        synchronized (team) {
            var active = visit;
            if (active == null) return;
            // The client can abort before opening the dialog, e.g. when missing equipment.
            boolean abandoned =
                    !active.entered
                            && !active.started
                            && System.nanoTime() - active.openedAt > TimeUnit.SECONDS.toNanos(15);
            if (abandoned || !valid(active)) exit();
        }
    }

    public void exit() {
        if (visit == null) return;
        synchronized (team) {
            var active = visit;
            if (active == null) return;
            visit = null;
            if (team.getPlayer().getScene() != active.traveler.getScene()) return;
            if (active.started) {
                // Remove the skill switches while the temporary actor still exists.
                team.getPlayer().sendPacket(new PacketAbilityChangeNotify(active.traveler));
                team.syncTeamAbilities();
            }
            if (active.previous == active.traveler) return;
            if (active.temporary) {
                replaceSlot(active.traveler, active.previous);
            } else if (team.getCurrentAvatarEntity() == active.traveler
                    && active.previous.isAlive()
                    && team.getActiveTeam().contains(active.previous)) {
                team.changeAvatar(active.previous.getAvatar().getGuid());
            }
        }
    }

    private void replaceSlot(EntityAvatar from, EntityAvatar to) {
        int slot = team.getActiveTeam().indexOf(from);
        if (slot < 0) return;
        boolean selected = team.getCurrentAvatarEntity() == from;
        team.getActiveTeam().set(slot, to);
        // The party itself did not change. Keep its resonances and skill charges intact.
        team.getWorld().broadcastPacket(new PacketSceneTeamUpdateNotify(team.getPlayer()));
        if (selected) {
            from.setMotionState(MotionState.MOTION_STATE_STANDBY);
            from.getScene().replaceEntity(from, to);
            team.getPlayer().sendPacket(new PacketChangeAvatarRsp(to.getAvatar().getGuid()));
        }
    }

    // Scene already owns its lock and will remove all active entities. Don't take the team lock
    // or send a replacement into the departing scene. Only the selection survives a scene change.
    public void leaveScene() {
        var active = visit;
        visit = null;
        if (active == null || active.temporary || team.getCurrentAvatarEntity() != active.traveler)
            return;
        int index = team.getActiveTeam().indexOf(active.previous);
        if (index >= 0) team.setCurrentCharacterIndex(index);
    }
}
