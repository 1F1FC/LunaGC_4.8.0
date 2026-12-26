package emu.grasscutter.server.packet.recv;

import emu.grasscutter.net.packet.*;
import emu.grasscutter.net.proto.GetPlayerSocialDetailReqOuterClass.GetPlayerSocialDetailReq;
import emu.grasscutter.net.proto.SocialDetailOuterClass.SocialDetail;
import emu.grasscutter.server.game.GameSession;
import emu.grasscutter.server.packet.send.PacketGetPlayerSocialDetailRsp;

@Opcodes(PacketOpcodes.GetPlayerSocialDetailReq)
public class HandlerGetPlayerSocialDetailReq extends PacketHandler {

    @Override
    public void handle(GameSession session, byte[] header, byte[] payload) throws Exception {
        GetPlayerSocialDetailReq req = GetPlayerSocialDetailReq.parseFrom(payload);

        SocialDetail.Builder detail = session.getServer().getSocialDetailByUid(req.getUid());

        if (detail != null) {
            var friends = session.getPlayer().getFriendsList();
            friends.loadFromDatabase();
            detail.setIsFriend(friends.isFriendsWith(req.getUid()));
            detail.setIsInBlacklist(friends.isBlocking(req.getUid()));
            detail.setRemarkName(friends.getRemarkName(req.getUid()));
            var target = session.getServer().getPlayerByUid(req.getUid(), true);
            if (target != null) {
                detail.setOnlineState(
                        target.isOnline()
                                ? emu.grasscutter.net.proto.FriendOnlineStateOuterClass.FriendOnlineState
                                        .FRIEND_ONLINE_STATE_ONLINE
                                : emu.grasscutter.net.proto.FriendOnlineStateOuterClass.FriendOnlineState
                                        .FRIEND_ONLINE_STATE_DISCONNECT);
                detail.setParam(target.isOnline() ? 0 : target.getProfile().getDaysSinceLogin());
            }
        }

        session.send(new PacketGetPlayerSocialDetailRsp(detail));
    }
}
