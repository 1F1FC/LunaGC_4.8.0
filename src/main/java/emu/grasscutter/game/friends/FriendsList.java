package emu.grasscutter.game.friends;

import emu.grasscutter.GameConstants;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.database.DatabaseHelper;
import emu.grasscutter.game.player.*;
import emu.grasscutter.net.proto.DealAddFriendResultTypeOuterClass.DealAddFriendResultType;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.packet.send.*;
import it.unimi.dsi.fastutil.ints.*;
import java.util.List;

public class FriendsList extends BasePlayerManager {
    // Cross-player friendship operations touch two lists. A shared reentrant lock prevents
    // reciprocal requests from each holding one player's monitor while waiting for the other.
    private static final Object FRIENDS_OPERATION_LOCK = new Object();

    private final Int2ObjectMap<Friendship> friends;
    private final Int2ObjectMap<Friendship> pendingFriends;
    private final Int2ObjectMap<Friendship> blacklist;

    private volatile boolean loaded = false;

    public FriendsList(Player player) {
        super(player);
        this.friends = new Int2ObjectOpenHashMap<Friendship>();
        this.pendingFriends = new Int2ObjectOpenHashMap<Friendship>();
        this.blacklist = new Int2ObjectOpenHashMap<>();
    }

    public boolean hasLoaded() {
        return loaded;
    }

    public Int2ObjectMap<Friendship> getFriends() {
        synchronized (FRIENDS_OPERATION_LOCK) {
            return friends;
        }
    }

    public Int2ObjectMap<Friendship> getPendingFriends() {
        synchronized (FRIENDS_OPERATION_LOCK) {
            return this.pendingFriends;
        }
    }

    public boolean isFriendsWith(int uid) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            return this.getFriends().containsKey(uid);
        }
    }

    private Friendship getFriendshipById(int id) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            Friendship friendship = this.getFriends().get(id);
            if (friendship == null) {
                friendship = this.getPendingFriendById(id);
            }
            if (friendship == null) friendship = blacklist.get(id);
            return friendship;
        }
    }

    private Friendship getFriendById(int id) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            return this.getFriends().get(id);
        }
    }

    private Friendship getPendingFriendById(int id) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            return this.getPendingFriends().get(id);
        }
    }

    public String getRemarkName(int uid) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            var friendship = getFriendById(uid);
            return friendship == null ? "" : friendship.getRemarkName();
        }
    }

    public void setFriendRemarkName(int uid, String remark) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            loadFromDatabase();
            var friendship = getFriendById(uid);
            int retcode = 0;
            if (uid != GameConstants.SERVER_CONSOLE_UID && friendship == null) {
                retcode = Retcode.RET_NOT_FRIEND_VALUE;
            } else if (remark.codePointCount(0, remark.length()) > 10) {
                retcode = Retcode.RET_REMARK_TOO_LONG_VALUE;
            } else {
                if (friendship == null) {
                    friendship = createServerFriendship();
                    friendship.setIsFriend(true);
                    addFriend(friendship);
                }
                friendship.setRemarkName(remark);
                friendship.save();
            }
            getPlayer()
                    .sendPacket(
                            new PacketSetFriendRemarkNameRsp(
                                    uid, retcode == 0 ? remark : getRemarkName(uid), retcode));
        }
    }

    protected Friendship createServerFriendship() {
        return new Friendship(getPlayer(), GameConstants.SERVER_CONSOLE_UID);
    }

    public boolean isBlocking(int uid) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            if (!getPlayer().isOnline() && !hasLoaded()) {
                // A read-only offline check must not cache an empty list before a new request is saved.
                return getStoredFriendships().stream()
                        .anyMatch(row -> row.getFriendId() == uid && row.isBlacklisted());
            }
            loadFromDatabase();
            return blacklist.containsKey(uid);
        }
    }

    public List<Friendship> getBlacklistSnapshot() {
        synchronized (FRIENDS_OPERATION_LOCK) {
            return List.copyOf(blacklist.values());
        }
    }

    public void addToBlacklist(int targetUid) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            loadFromDatabase();
            if (targetUid == getPlayer().getUid()) {
                getPlayer()
                        .sendPacket(new PacketAddBlacklistRsp(null, Retcode.RET_CANNOT_ADD_SELF_FRIEND_VALUE));
                return;
            }
            var existing = blacklist.get(targetUid);
            if (existing != null) {
                getPlayer()
                        .sendPacket(
                                new PacketAddBlacklistRsp(existing, Retcode.RET_ALREADY_IN_BLACKLIST_VALUE));
                return;
            }
            Player target = getPlayer().getServer().getPlayerByUid(targetUid, true);
            if (target == null) {
                getPlayer().sendPacket(new PacketAddBlacklistRsp(null, Retcode.RET_PLAYER_NOT_EXIST_VALUE));
                return;
            }
            var friendship = getFriendshipById(targetUid);
            if (friendship == null) friendship = createFriendship(getPlayer(), target, getPlayer());
            removeRelationship(friendship, target);
            friendship.setIsFriend(false);
            friendship.setBlacklisted(true);
            friendship.setRemarkName("");
            blacklist.put(targetUid, friendship);
            friendship.save();
            getPlayer().sendPacket(new PacketAddBlacklistRsp(friendship, 0));
            getPlayer().sendPacket(new PacketGetPlayerFriendListRsp(getPlayer()));
            getPlayer().sendPacket(new PacketGetPlayerAskFriendListRsp(getPlayer()));
        }
    }

    public void removeFromBlacklist(int targetUid) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            loadFromDatabase();
            var friendship = blacklist.remove(targetUid);
            if (friendship != null) friendship.delete();
            getPlayer()
                    .sendPacket(
                            new PacketRemoveBlacklistRsp(
                                    targetUid, friendship == null ? Retcode.RET_PLAYER_NOT_IN_BLACKLIST_VALUE : 0));
        }
    }

    // Remove friendship/request rows on both sides, retaining any independent reverse block.
    private void removeRelationship(Friendship friendship, Player target) {
        int targetUid = friendship.getFriendId();
        var friend = friends.remove(targetUid);
        pendingFriends.remove(targetUid);
        if (friend != null) getPlayer().sendPacket(new PacketDeleteFriendNotify(targetUid));
        Friendship reverse;
        if (target != null && target.isOnline()) {
            var theirs = target.getFriendsList();
            theirs.loadFromDatabase();
            reverse = theirs.getFriendshipById(getPlayer().getUid());
            if (reverse != null && !reverse.isBlacklisted()) {
                theirs.friends.remove(getPlayer().getUid());
                theirs.pendingFriends.remove(getPlayer().getUid());
                if (reverse.isFriend())
                    target.sendPacket(new PacketDeleteFriendNotify(getPlayer().getUid()));
                else target.sendPacket(new PacketGetPlayerAskFriendListRsp(target));
            }
        } else {
            reverse = getReverseFriendship(friendship);
        }
        if (reverse != null && !reverse.isBlacklisted()) reverse.delete();
    }

    public void addFriend(Friendship friendship) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            getFriends().put(friendship.getFriendId(), friendship);
        }
    }

    public void addPendingFriend(Friendship friendship) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            getPendingFriends().put(friendship.getFriendId(), friendship);
        }
    }

    public void handleFriendRequest(int targetUid, DealAddFriendResultType result) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            // Check if player has sent friend request
            Friendship myFriendship = this.getPendingFriendById(targetUid);
            if (myFriendship == null) {
                getPlayer()
                        .sendPacket(
                                new PacketDealAddFriendRsp(
                                        targetUid, result, Retcode.RET_PLAYER_NOT_ASK_FRIEND_VALUE));
                return;
            }

            // Make sure asker cant do anything
            if (myFriendship.getAskerId() == this.getPlayer().getUid()) {
                getPlayer()
                        .sendPacket(
                                new PacketDealAddFriendRsp(
                                        targetUid, result, Retcode.RET_PLAYER_NOT_ASK_FRIEND_VALUE));
                return;
            }

            Player target = getPlayer().getServer().getPlayerByUid(targetUid, true);
            if (target == null) {
                getPlayer()
                        .sendPacket(
                                new PacketDealAddFriendRsp(targetUid, result, Retcode.RET_PLAYER_NOT_EXIST_VALUE));
                return; // Should never happen
            }

            if (target.isOnline()) target.getFriendsList().loadFromDatabase();
            if (isBlocking(targetUid) || target.getFriendsList().isBlocking(getPlayer().getUid())) {
                getPlayer()
                        .sendPacket(
                                new PacketDealAddFriendRsp(
                                        targetUid,
                                        result,
                                        isBlocking(targetUid)
                                                ? Retcode.RET_BLACKLIST_PLAYER_CANNOT_ADD_FRIEND_VALUE
                                                : Retcode.RET_IN_TARGET_BLACKLIST_VALUE));
                return;
            }

            // Get target's friendship
            Friendship theirFriendship = null;
            if (target.isOnline()) {
                theirFriendship = target.getFriendsList().getPendingFriendById(this.getPlayer().getUid());
            } else {
                theirFriendship = getReverseFriendship(myFriendship);
            }

            if (theirFriendship == null) {
                // They dont have us on their friends list anymore, rip
                this.getPendingFriends().remove(targetUid);
                myFriendship.delete();
                getPlayer()
                        .sendPacket(
                                new PacketDealAddFriendRsp(
                                        targetUid, result, Retcode.RET_PLAYER_NOT_ASK_FRIEND_VALUE));
                return;
            }

            // Handle
            if (result
                    == DealAddFriendResultType.DEAL_ADD_FRIEND_RESULT_TYPE_ACCEPT) { // Request accepted
                myFriendship.setIsFriend(true);
                theirFriendship.setIsFriend(true);

                this.getPendingFriends().remove(targetUid);
                this.addFriend(myFriendship);

                if (target.isOnline()) {
                    target.getFriendsList().getPendingFriends().remove(this.getPlayer().getUid());
                    target.getFriendsList().addFriend(theirFriendship);
                }

                myFriendship.save();
                theirFriendship.save();
            } else { // Request declined
                // Delete from my pending friends
                this.getPendingFriends().remove(targetUid);
                myFriendship.delete();
                // Delete from target uid
                if (target.isOnline()) {
                    target.getFriendsList().getPendingFriends().remove(this.getPlayer().getUid());
                }
                theirFriendship.delete();
            }

            // Packet
            this.getPlayer().sendPacket(new PacketDealAddFriendRsp(targetUid, result));
            getPlayer().sendPacket(new PacketGetPlayerFriendListRsp(getPlayer()));
            getPlayer().sendPacket(new PacketGetPlayerAskFriendListRsp(getPlayer()));
            if (target.isOnline()) {
                target.sendPacket(new PacketGetPlayerFriendListRsp(target));
            }
        }
    }

    public void deleteFriend(int targetUid) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            loadFromDatabase();
            Friendship friendship = getFriendById(targetUid);
            if (friendship == null) {
                getPlayer().sendPacket(new PacketDeleteFriendRsp(targetUid, Retcode.RET_NOT_FRIEND_VALUE));
                return;
            }
            removeRelationship(friendship, getPlayer().getServer().getPlayerByUid(targetUid));
            friendship.delete();
            getPlayer().sendPacket(new PacketDeleteFriendRsp(targetUid));
        }
    }

    public void sendFriendRequest(int targetUid) {
        synchronized (FRIENDS_OPERATION_LOCK) {
            Player target = getPlayer().getServer().getPlayerByUid(targetUid, true);
            Grasscutter.getLogger()
                    .info(
                            "[Social48] FRIEND uid={} target={} exists={} online={} pending={} friends={}",
                            getPlayer().getUid(),
                            targetUid,
                            target != null,
                            target != null && target.isOnline(),
                            getPendingFriends().containsKey(targetUid),
                            isFriendsWith(targetUid));

            if (target == null || target == this.getPlayer()) {
                getPlayer()
                        .sendPacket(
                                new PacketAskAddFriendRsp(
                                        targetUid,
                                        target == null
                                                ? Retcode.RET_PLAYER_NOT_EXIST_VALUE
                                                : Retcode.RET_CANNOT_ADD_SELF_FRIEND_VALUE));
                return;
            }

            loadFromDatabase();
            if (target.isOnline()) target.getFriendsList().loadFromDatabase();
            if (isBlocking(targetUid) || target.getFriendsList().isBlocking(getPlayer().getUid())) {
                getPlayer()
                        .sendPacket(
                                new PacketAskAddFriendRsp(
                                        targetUid,
                                        isBlocking(targetUid)
                                                ? Retcode.RET_BLACKLIST_PLAYER_CANNOT_ADD_FRIEND_VALUE
                                                : Retcode.RET_IN_TARGET_BLACKLIST_VALUE));
                return;
            }

            // Check if friend already exists
            if (this.getPendingFriends().containsKey(targetUid)
                    || this.getFriends().containsKey(targetUid)) {
                getPlayer()
                        .sendPacket(
                                new PacketAskAddFriendRsp(
                                        targetUid,
                                        isFriendsWith(targetUid)
                                                ? Retcode.RET_PLAYER_ALREADY_IS_FRIEND_VALUE
                                                : Retcode.RET_ALREADY_SENT_ADD_REQUEST_VALUE));
                return;
            }

            // Create friendships
            Friendship myFriendship = createFriendship(getPlayer(), target, getPlayer());
            Friendship theirFriendship = createFriendship(target, getPlayer(), getPlayer());

            // Add pending lists
            this.addPendingFriend(myFriendship);

            if (target.isOnline()) {
                target.getFriendsList().addPendingFriend(theirFriendship);
                target.sendPacket(new PacketAskAddFriendNotify(theirFriendship));
            }

            // Save
            myFriendship.save();
            theirFriendship.save();

            // Packets
            this.getPlayer().sendPacket(new PacketAskAddFriendRsp(targetUid));
        }
    }

    protected Friendship createFriendship(Player owner, Player friend, Player asker) {
        return new Friendship(owner, friend, asker);
    }

    protected Friendship getReverseFriendship(Friendship friendship) {
        return DatabaseHelper.getReverseFriendship(friendship);
    }

    /** Gets total amount of potential friends */
    public int getFullFriendCount() {
        synchronized (FRIENDS_OPERATION_LOCK) {
            return this.getPendingFriends().size() + this.getFriends().size();
        }
    }

    public void loadFromDatabase() {
        synchronized (FRIENDS_OPERATION_LOCK) {
            if (this.hasLoaded()) {
                return;
            }

            // Get friendships from the db
            List<Friendship> friendships = getStoredFriendships();
            friendships.forEach(this::loadFriendFromDatabase);

            // Set loaded flag
            this.loaded = true;
        }
    }

    public List<Friendship> getFriendsSnapshot() {
        synchronized (FRIENDS_OPERATION_LOCK) {
            return List.copyOf(friends.values());
        }
    }

    public List<Friendship> getPendingFriendsSnapshot() {
        synchronized (FRIENDS_OPERATION_LOCK) {
            return List.copyOf(pendingFriends.values());
        }
    }

    protected List<Friendship> getStoredFriendships() {
        return DatabaseHelper.getFriends(player);
    }

    private void loadFriendFromDatabase(Friendship friendship) {
        // Set friendship owner
        friendship.setOwner(getPlayer());

        // Blacklists are directional and survive the absence of a reverse friendship.
        if (friendship.isBlacklisted()) {
            blacklist.put(friendship.getFriendId(), friendship);
            return;
        }
        // The console is a virtual friend and has no reverse database row.
        if (friendship.getFriendId() == GameConstants.SERVER_CONSOLE_UID) {
            friends.put(friendship.getFriendId(), friendship);
            return;
        }
        // This also supports reading an offline player's persisted blacklist.
        var server = getPlayer().isOnline() ? getPlayer().getServer() : Grasscutter.getGameServer();
        Player friend = server == null ? null : server.getPlayerByUid(friendship.getFriendId());
        if (friend != null) {
            // Set friend to online mode
            friendship.setFriendProfile(friend);

            // Update our status on friend's client if theyre online
            if (getPlayer().isOnline() && friend.getFriendsList().hasLoaded()) {
                Friendship theirFriendship =
                        friend.getFriendsList().getFriendshipById(getPlayer().getUid());
                if (theirFriendship != null && !theirFriendship.isBlacklisted()) {
                    // Update friend profile
                    theirFriendship.setFriendProfile(getPlayer());
                } else {
                    // They dont have us on their friends list anymore, rip
                    friendship.delete();
                    return;
                }
            }
        }

        // Finally, load to our friends list
        if (friendship.isFriend()) {
            getFriends().put(friendship.getFriendId(), friendship);
        } else {
            getPendingFriends().put(friendship.getFriendId(), friendship);
            // TODO - Hacky fix to force client to see a notification for a friendship
            if (getPlayer().isOnline() && friendship.getAskerId() != getPlayer().getUid()) {
                getPlayer().getSession().send(new PacketAskAddFriendNotify(friendship));
            }
        }
    }

    public void save() {
        // Update all our friends
        List<Friendship> friendships = DatabaseHelper.getReverseFriends(getPlayer());
        for (Friendship friend : friendships) {
            friend.setFriendProfile(this.getPlayer());
            friend.save();
        }
    }
}
