package emu.grasscutter.game.friends;

import dev.morphia.annotations.*;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.game.home.GameHome;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.net.proto.FriendEnterHomeOptionOuterClass;
import emu.grasscutter.utils.Utils;
import lombok.Getter;
import org.jetbrains.annotations.Nullable;

@Entity
@Getter
public class PlayerProfile {
    @AlsoLoad("id")
    private int uid;

    private int nameCard;
    private int avatarId;
    private int headImageId;
    private int costumeId;
    private String name;
    private String signature;

    private int playerLevel;
    private int worldLevel;
    private int lastActiveTime;

    private boolean isInDuel = false; // TODO: Implement duels. (TCG)
    private boolean isDuelObservable = false; // TODO: Implement duels. (TCG)

    @Getter private int enterHomeOption;

    @Deprecated // Morphia only
    public PlayerProfile() {}

    public PlayerProfile(int uid) {
        this.uid = uid;
    }

    public PlayerProfile(Player player) {
        this.uid = player.getUid();
        this.syncWithCharacter(player);
    }

    @Nullable public Player getPlayer() {
        var server = Grasscutter.getGameServer();
        if (server == null) return null;
        var player = server.getPlayerByUid(this.getUid(), true);
        this.syncWithCharacter(player);
        if (player != null && !player.isOnline()) {
            var stored = player.getProfile();
            if (stored != this && stored.getLastActiveTime() > 0) {
                this.lastActiveTime = stored.getLastActiveTime();
            }
        }
        // Loading an offline database record does not make it an online player.
        return player != null && player.isOnline() ? player : null;
    }

    public void updateLastActiveTime() {
        this.lastActiveTime = Utils.getCurrentSeconds();
    }

    public int getDaysSinceLogin() {
        return (int) (Math.max(0L, (long) Utils.getCurrentSeconds() - getLastActiveTime()) / 86400);
    }

    public void syncWithCharacter(Player player) {
        if (player == null) {
            return;
        }

        this.uid = player.getUid();
        this.name = player.getNickname();
        this.avatarId = player.getHeadImage();
        var picture = player.getProfilePicture();
        this.headImageId = picture.getHeadImageId();
        this.costumeId = picture.getCostumeId();
        this.signature = player.getSignature();
        this.nameCard = player.getNameCardId();
        this.playerLevel = player.getLevel();
        this.worldLevel = player.getWorldLevel();
        if (player.isOnline()) {
            this.enterHomeOption =
                    player
                            .tryGetHome()
                            .map(GameHome::getEnterHomeOption)
                            .orElse(
                                    FriendEnterHomeOptionOuterClass.FriendEnterHomeOption
                                            .FRIEND_ENTER_HOME_OPTION_REFUSE_VALUE);
            this.updateLastActiveTime();
        }
        // Reading or deserializing an offline profile must preserve its saved timestamp.
    }
}
