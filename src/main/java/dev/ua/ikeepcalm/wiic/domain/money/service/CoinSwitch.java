package dev.ua.ikeepcalm.wiic.domain.money.service;

import dev.ua.ikeepcalm.wiic.WIIC;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * The coin kill switch and the automatic coin freeze.
 *
 * <p>Off blocks coin deposits, withdrawals, splits, tidying and villager coin
 * payments. Wallet balances, /pay and the shops keep working. The state is kept in
 * {@code plugins/WIIC/coin-state.yml} so a freeze survives a restart until staff run
 * {@code /wiic coins on}. The config key {@code coins.enabled} is the master switch:
 * false there keeps coins off regardless of this file.
 */
public class CoinSwitch {

    private final WIIC plugin;
    private final File file;
    private boolean runtimeEnabled = true;
    private boolean frozen = false;
    private String frozenReason = "";

    /** Recent holds: {millis, mark}. Guarded by this. */
    private final Deque<Object[]> recentHolds = new ArrayDeque<>();

    public CoinSwitch(WIIC plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "coin-state.yml");
        load();
    }

    public synchronized boolean isEnabled() {
        return plugin.getConfig().getBoolean("coins.enabled", true) && runtimeEnabled && !frozen;
    }

    public synchronized boolean isFrozen() {
        return frozen;
    }

    public synchronized boolean isRuntimeEnabled() {
        return runtimeEnabled;
    }

    public synchronized String frozenReason() {
        return frozenReason;
    }

    /** Why coins are off right now, or null when they are on. */
    public synchronized String offReason() {
        if (!plugin.getConfig().getBoolean("coins.enabled", true)) return "coins.enabled is false in config.yml";
        if (frozen) return "frozen: " + frozenReason;
        if (!runtimeEnabled) return "switched off with /wiic coins off";
        return null;
    }

    public synchronized void setEnabled(boolean enabled) {
        runtimeEnabled = enabled;
        if (enabled && frozen) {
            frozen = false;
            frozenReason = "";
        }
        save();
    }

    public synchronized void freeze(String reason) {
        if (frozen) return;
        frozen = true;
        frozenReason = reason == null ? "" : reason;
        save();
    }

    /**
     * Records a hold of copied or forged coins and applies the freeze rule: three or
     * more different marks with copies inside the window, or a single hold worth more
     * than the value limit, freezes coins and alerts staff.
     */
    public synchronized void recordHold(String mark, long valueCoppets) {
        String alertText = null;
        long now = System.currentTimeMillis();
        long windowMillis = TimeUnit.MINUTES.toMillis(Math.max(1, plugin.getConfig().getLong("ledger.alerts.freeze-window-minutes", 60)));
        int markLimit = Math.max(1, plugin.getConfig().getInt("ledger.alerts.freeze-mark-count", 3));
        long valueLimit = plugin.getConfig().getLong("ledger.alerts.freeze-value-coppets", 4096);

        if (mark != null) recentHolds.addLast(new Object[]{now, mark});
        while (!recentHolds.isEmpty() && now - (Long) recentHolds.peekFirst()[0] > windowMillis) {
            recentHolds.removeFirst();
        }
        Set<String> marks = new HashSet<>();
        for (Object[] entry : recentHolds) marks.add((String) entry[1]);
        if (marks.size() >= markLimit) {
            alertText = marks.size() + " different coin marks with copies in " + (windowMillis / 60000) + " minutes";
        } else if (valueCoppets > valueLimit) {
            alertText = "copied or forged coins worth " + valueCoppets + " c held at once (limit " + valueLimit + " c)";
        }
        if (alertText != null && !frozen) {
            freeze(alertText);
            AlertService alerts = plugin.getAlerts();
            if (alerts != null) {
                alerts.send("COIN FREEZE", "Coins are frozen automatically: " + alertText
                        + ". Deposits, withdrawals, splits and villager coin trades are off. Wallet, /pay and shops still work. Run /wiic coins on after the fix.");
            }
        }
    }

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        runtimeEnabled = config.getBoolean("enabled", true);
        frozen = config.getBoolean("frozen", false);
        frozenReason = config.getString("frozen-reason", "");
    }

    private void save() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("enabled", runtimeEnabled);
        config.set("frozen", frozen);
        config.set("frozen-reason", frozenReason);
        config.set("saved-at", Instant.now().toString());
        try {
            plugin.getDataFolder().mkdirs();
            config.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save coin-state.yml: " + e.getMessage());
        }
    }
}
