package emu.grasscutter.command.commands;

import static emu.grasscutter.utils.lang.Language.translate;
import static emu.grasscutter.config.Configuration.GAME_OPTIONS;

import emu.grasscutter.command.*;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.player.*;
import emu.grasscutter.server.packet.send.PacketOpenStateChangeNotify;
import java.util.*;

@Command(
        label = "unlockall",
        usage = {""},
        permission = "player.unlockall",
        permissionTargeted = "player.unlockall.others")
public final class UnlockAllCommand implements CommandHandler {

    @Override
    public void execute(Player sender, Player targetPlayer, List<String> args) {
        Map<Integer, Integer> unlocked = new HashMap<>();

        for (var state : GameData.getOpenStateList()) {
            // Don't unlock blacklisted open states.
            if (PlayerProgressManager.BLACKLIST_OPEN_STATES.contains(state.getId())) {
                continue;
            }

            if (targetPlayer.getProgressManager().getOpenState(state.getId()) == 0) {
                targetPlayer.getOpenStates().put(state.getId(), 1);
            }

            // Resend existing states too: an earlier notification may not have reached the client.
            int value = targetPlayer.getProgressManager().getOpenState(state.getId());
            if (state.getId() == 45 && !GAME_OPTIONS.resinOptions.resinUsage) {
                value = 0; // Match the login snapshot when resin is disabled by configuration.
            }
            unlocked.put(state.getId(), value);
        }

        targetPlayer.getPlayerProgress().setDailyTaskCitiesUnlocked(true);
        ScenePointUnlocks.unlockAll(targetPlayer);
        targetPlayer.save();
        targetPlayer.sendPacket(new PacketOpenStateChangeNotify(unlocked));
        DailyTaskUnlock52.send(targetPlayer);
        ScenePointUnlocks.send(targetPlayer);

        CommandHandler.sendMessage(
                sender, translate(sender, "commands.unlockall.success", targetPlayer.getNickname()));
    }
}
