package emu.grasscutter.game.managers;

import static emu.grasscutter.config.Configuration.GAME_OPTIONS;
import static emu.grasscutter.game.props.PlayerProperty.PROP_PLAYER_RESIN;

import emu.grasscutter.game.inventory.GameItem;
import emu.grasscutter.game.player.*;
import emu.grasscutter.game.props.*;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import emu.grasscutter.server.packet.send.*;
import emu.grasscutter.utils.Utils;

public class ResinManager extends BasePlayerManager {
    public static final int MAX_RESIN_BUYING_COUNT = 6;
    public static final int AMOUNT_TO_ADD = 60;
    public static final int[] HCOIN_NUM_TO_BUY_RESIN = new int[] {50, 100, 100, 150, 200, 200};

    public ResinManager(Player player) {
        super(player);
    }

    private int balance() {
        return player.getProperty(PROP_PLAYER_RESIN);
    }

    private int cap() {
        return Math.max(0, Math.min(GAME_OPTIONS.resinOptions.cap, PROP_PLAYER_RESIN.getMax()));
    }

    private int interval() {
        return Math.max(1, GAME_OPTIONS.resinOptions.rechargeTime);
    }

    private void notifyChange() {
        player.sendPacket(new PacketResinChangeNotify(player));
    }

    // Keep the existing partial interval when spending or refilling below the cap.
    private void updateTimer(int now) {
        if (balance() >= cap()) {
            player.setNextResinRefresh(0);
        } else if (player.getNextResinRefresh() <= 0) {
            player.setNextResinRefresh(now + interval());
        }
    }

    // A claim or a refill may arrive between the timer deadline and the next player tick.
    private void settleIfDue() {
        int due = player.getNextResinRefresh();
        int now = Utils.getCurrentSeconds();
        if (due > 0 && due <= now) refresh(now, true);
    }

    public synchronized boolean useResin(int amount) {
        if (amount < 0) return false;
        if (amount == 0 || !GAME_OPTIONS.resinOptions.resinUsage) return true;

        settleIfDue();
        int current = balance();
        if (current < amount || !player.setProperty(PROP_PLAYER_RESIN, current - amount)) return false;
        updateTimer(Utils.getCurrentSeconds());
        notifyChange();
        player
                .getBattlePassManager()
                .triggerMission(WatcherTriggerType.TRIGGER_COST_MATERIAL, 106, amount);
        return true;
    }

    public boolean useCondensedResin(int amount) {
        if (amount <= 0) return false;
        return !GAME_OPTIONS.resinOptions.resinUsage || player.getInventory().payItem(220007, amount);
    }

    public void addResin(int amount) {
        tryAddResin(amount);
    }

    /** Reject the whole refill if it would consume an item without granting its full value. */
    public synchronized boolean tryAddResin(int amount) {
        if (!GAME_OPTIONS.resinOptions.resinUsage || amount <= 0) return false;
        settleIfDue();
        int current = balance();
        if (amount > PROP_PLAYER_RESIN.getMax() - current
                || !player.setProperty(PROP_PLAYER_RESIN, current + amount)) return false;
        updateTimer(Utils.getCurrentSeconds());
        notifyChange();
        return true;
    }

    /** Apply all elapsed intervals, keeping the next deadline anchored to the saved clock. */
    private void refresh(int now, boolean send) {
        int current = balance();
        int next = player.getNextResinRefresh();
        if (current >= cap() || next <= 0) {
            // Clearing a stale deadline must never reduce a manually overfilled balance.
            updateTimer(now);
            if (send && next != player.getNextResinRefresh()) notifyChange();
            return;
        }
        if (now < next) return;

        int period = interval();
        int gained = Math.min(cap() - current, 1 + (now - next) / period);
        if (!player.setProperty(PROP_PLAYER_RESIN, current + gained, send)) return;
        player.setNextResinRefresh(balance() >= cap() ? 0 : next + gained * period);
        if (send) notifyChange();
    }

    public synchronized void rechargeResin() {
        if (GAME_OPTIONS.resinOptions.resinUsage) refresh(Utils.getCurrentSeconds(), true);
    }

    /** Player sends the initial property snapshot and resin notification after this step. */
    public synchronized void onPlayerLogin() {
        if (!GAME_OPTIONS.resinOptions.resinUsage) {
            player.setProperty(PROP_PLAYER_RESIN, cap(), false);
            player.setNextResinRefresh(0);
            return;
        }
        player.getProperties().putIfAbsent(PROP_PLAYER_RESIN.getId(), cap());
        refresh(Utils.getCurrentSeconds(), false);
    }

    public synchronized void resetBuyCount(boolean notify) {
        if (player.getResinBuyCount() == 0) return;
        player.setResinBuyCount(0);
        if (notify) notifyChange();
    }

    public int buy() {
        // Inventory operations that grant resin already acquire these locks in this order.
        synchronized (player.getInventory()) {
            synchronized (this) {
                if (!GAME_OPTIONS.resinOptions.resinUsage) return Retcode.RET_RESIN_OPENSTATE_OFF_VALUE;
                int bought = player.getResinBuyCount();
                if (bought < 0 || bought >= MAX_RESIN_BUYING_COUNT) {
                    return Retcode.RET_RESIN_BOUGHT_COUNT_EXCEEDED_VALUE;
                }
                settleIfDue();
                if (balance() > PROP_PLAYER_RESIN.getMax() - AMOUNT_TO_ADD) {
                    return Retcode.RET_RESIN_EXCEED_LIMIT_VALUE;
                }
                int price = HCOIN_NUM_TO_BUY_RESIN[bought];
                int primogems = player.getPrimogems();
                if (primogems < price || !player.setPrimogems(primogems - price)) {
                    return Retcode.RET_HCOIN_NOT_ENOUGH_VALUE;
                }
                player.setResinBuyCount(bought + 1);
                if (!tryAddResin(AMOUNT_TO_ADD)) {
                    player.setResinBuyCount(bought);
                    player.setPrimogems(primogems);
                    return Retcode.RET_RESIN_GAIN_FAILED_VALUE;
                }
                player.setProperty(PlayerProperty.PROP_PLAYER_WAIT_SUB_HCOIN, 0);
                player.sendPacket(
                        new PacketItemAddHintNotify(new GameItem(106, AMOUNT_TO_ADD), ActionReason.BuyResin));
                return 0;
            }
        }
    }
}
