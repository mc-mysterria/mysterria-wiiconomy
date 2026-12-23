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
 * The coin kill switch, and the alert that tells staff when to use it.
 *
 * <p>Off blocks coin deposits, withdrawals, splits, tidying and villager coin
 * payments. Wallet balances, /pay and the shops keep working. The state is kept in
 * {@code plugins/WIIC/coin-state.yml} so it survives a restart until staff run
 * {@code /wiic coins on}. The config key {@code coins.enabled} is the master switch:
 * false there keeps coins off regardless of this file.
 */
public class CoinSwitch {

    private final WIIC plugin;
    private final File file;
    private boolean runtimeEnabled = true;

    /** Recent holds: {millis, mark}. Guarded by this. */
    private final Deque<Object[]> recentHolds = new ArrayDeque<>();

    public CoinSwitch(WIIC plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "coin-state.yml");
        load();
    }

    public synchronized boolean isEnabled() {
        return plugin.getConfig().getBoolean("coins.enabled", true) && runtimeEnabled;
    }

    public synchronized boolean isRuntimeEnabled() {
        return runtimeEnabled;
    }

    /** Why coins are off right now, or null when they are on. */
    public synchronized String offReason() {
        if (!plugin.getConfig().getBoolean("coins.enabled", true)) return "coins.enabled is false in config.yml";
        if (!runtimeEnabled) return "switched off with /wiic coins off";
        return null;
    }

    public synchronized void setEnabled(boolean enabled) {
        runtimeEnabled = enabled;
        save();
    }

    /**
     * Records a hold of copied or forged coins and tells staff when it looks like a working dupe: several different
     * marks with copies inside the window, or one hold above the value limit. It never switches coins off by itself,
     * because copies can't be paid in and one cheater must not stop coins for everyone.
     */
    public synchronized void recordHold(String mark, long valueCoppets) {
        long now = System.currentTimeMillis();
        long windowMillis = TimeUnit.MINUTES.toMillis(Math.max(1, plugin.getConfig().getLong("ledger.alerts.dupe-window-minutes", 60)));
        int markLimit = Math.max(1, plugin.getConfig().getInt("ledger.alerts.dupe-mark-count", 3));
        long valueLimit = plugin.getConfig().getLong("ledger.alerts.dupe-value-coppets", 4096);

        if (mark != null) recentHolds.addLast(new Object[]{now, mark});
        while (!recentHolds.isEmpty() && now - (Long) recentHolds.peekFirst()[0] > windowMillis) {
            recentHolds.removeFirst();
        }
        Set<String> marks = new HashSet<>();
        for (Object[] entry : recentHolds) marks.add((String) entry[1]);
        String why;
        if (marks.size() >= markLimit) {
            why = marks.size() + " different coin marks with copies in " + (windowMillis / 60000) + " minutes";
        } else if (valueCoppets > valueLimit) {
            why = "copied or forged coins worth " + valueCoppets + " c held at once";
        } else {
            return;
        }
        recentHolds.clear();
        AlertService alerts = plugin.getAlerts();
        if (alerts != null) {
            alerts.send("POSSIBLE COIN DUPE", why + ". The copies are held and coins still work. "
                    + "To stop coins for everyone, run /wiic coins off.");
        }
    }

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        runtimeEnabled = config.getBoolean("enabled", true);
    }

    private void save() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("enabled", runtimeEnabled);
        config.set("saved-at", Instant.now().toString());
        try {
            plugin.getDataFolder().mkdirs();
            config.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save coin-state.yml: " + e.getMessage());
        }
    }
}
