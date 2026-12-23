package dev.ua.ikeepcalm.wiic.domain.shop.model;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.config.ShopConfig;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * The shop's money-sink regulator. Coppets spent in {@code /shop} are destroyed
 * (withdrawn, never redeposited); this class periodically measures the server's
 * total money supply and turns that into a price multiplier, so a wealthier server
 * pays more per block and a drained one pays less — the sink self-regulates instead
 * of needing to be hand-tuned as the economy grows.
 *
 * <pre>
 * raw      = (supply / baseline) ^ elasticity
 * smoothed = alpha * raw + (1 - alpha) * previous smoothed value      (EMA)
 * index    = clamp(smoothed, min-multiplier, max-multiplier)
 * </pre>
 *
 * <p>Scans run fully async on a timer ({@code market.scan-interval-minutes}) — summing
 * every account's balance is N calls into iConomyUnlocked and may be DB-backed, so it
 * must never block a GUI open or a purchase. The index and baseline are persisted to
 * {@code market-state.yml} so a restart doesn't reset the market to neutral.
 */
public class MarketIndex {

    private final WIIC plugin;
    private final ShopConfig shopConfig;
    private final File file;

    private volatile double baseline;
    private volatile double smoothedIndex = 1.0;
    private volatile double lastSupply;
    private BukkitTask task;

    public MarketIndex(WIIC plugin, ShopConfig shopConfig) {
        this.plugin = plugin;
        this.shopConfig = shopConfig;
        this.file = new File(plugin.getDataFolder(), "market-state.yml");
        load();
    }

    /** Starts the periodic async scan. Call once during enable. */
    public void start() {
        stop();
        long periodTicks = shopConfig.scanIntervalMinutes() * 60L * 20L;
        task = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::scan, 20L * 10, periodTicks);
    }

    /** Cancels the periodic scan. Call during disable. */
    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    /** The current smoothed, clamped price multiplier. Safe to call from any thread. */
    public double currentIndex() {
        return smoothedIndex;
    }

    public double currentSupply() {
        return lastSupply;
    }

    public double currentBaseline() {
        return baseline;
    }

    /** Runs one scan synchronously on the calling thread. Intended to be called off the main thread. */
    public void scan() {
        if (WIIC.getEcon() == null) return;

        double supply;
        try {
            if (shopConfig.medianActiveSource()) {
                Double medianVal = sampleMedianActiveWallet();
                if (medianVal == null) {
                    // Not enough active players yet: keep neutral/current multiplier.
                    return;
                }
                supply = medianVal;
            } else {
                supply = shopConfig.onlineSampleOnly() ? sampleOnlineSupply() : sampleFullSupply();
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Market supply scan failed: " + e.getMessage());
            return;
        }

        double configuredBaseline = shopConfig.baseline();
        double newBaseline = baseline;
        if (configuredBaseline > 0) {
            newBaseline = configuredBaseline;
        } else if (newBaseline <= 0) {
            newBaseline = Math.max(1, supply);
        }

        double raw = newBaseline > 0 ? Math.pow(supply / newBaseline, shopConfig.elasticity()) : 1.0;
        double alpha = shopConfig.smoothingAlpha();
        double next = alpha * raw + (1 - alpha) * smoothedIndex;
        double clamped = Math.min(shopConfig.maxMultiplier(), Math.max(shopConfig.minMultiplier(), next));

        baseline = newBaseline;
        smoothedIndex = clamped;
        lastSupply = supply;
        save();
    }

    /** Wallets and coins: money taken out as coins is still money, so withdrawing must not make the shop cheaper. */
    private double sampleFullSupply() {
        double total = plugin.getMintBook() != null ? plugin.getMintBook().coinsOutValue() : 0;
        for (UUID uuid : WIIC.getEcon().getUUIDNameMap().keySet()) {
            BigDecimal balance = WIIC.getEcon().balance("iConomyUnlocked", uuid);
            if (balance != null) total += balance.doubleValue();
        }
        return total;
    }

    private double sampleOnlineSupply() {
        double total = 0;
        for (Player player : Bukkit.getOnlinePlayers()) {
            BigDecimal balance = WIIC.getEcon().balance("iConomyUnlocked", player.getUniqueId());
            if (balance != null) total += balance.doubleValue();
        }
        return total;
    }

    /**
     * Median wallet balance among players active within {@code market.active-window-days},
     * excluding system accounts such as The Narrator. Returns null when fewer than
     * {@code market.min-active-players} qualify.
     */
    private Double sampleMedianActiveWallet() {
        long cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(shopConfig.activeWindowDays());
        Set<String> excluded = shopConfig.excludedAccounts();
        List<Double> wallets = new ArrayList<>();
        for (Map.Entry<UUID, String> entry : WIIC.getEcon().getUUIDNameMap().entrySet()) {
            UUID uuid = entry.getKey();
            String name = entry.getValue();
            if (name != null && excluded.contains(name.toLowerCase())) continue;
            if (excluded.contains(uuid.toString().toLowerCase())) continue;
            OfflinePlayer offline = Bukkit.getOfflinePlayer(uuid);
            if (!offline.isOnline() && offline.getLastSeen() < cutoff) continue;
            BigDecimal balance = WIIC.getEcon().balance("iConomyUnlocked", uuid);
            if (balance != null) wallets.add(balance.doubleValue());
        }
        if (wallets.size() < shopConfig.minActivePlayers()) return null;
        return computeMedian(wallets);
    }

    /** Pure median helper (visible for tests). */
    public static double computeMedian(List<Double> values) {
        if (values == null || values.isEmpty()) return 0.0;
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int mid = sorted.size() / 2;
        if (sorted.size() % 2 == 1) return sorted.get(mid);
        return (sorted.get(mid - 1) + sorted.get(mid)) / 2.0;
    }

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        baseline = config.getDouble("baseline", 0);
        smoothedIndex = config.getDouble("index", 1.0);
        lastSupply = config.getDouble("last-supply", 0);
    }

    private synchronized void save() {
        YamlConfiguration config = new YamlConfiguration();
        config.set("baseline", baseline);
        config.set("index", smoothedIndex);
        config.set("last-supply", lastSupply);
        try {
            config.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to save market-state.yml: " + e.getMessage());
        }
    }
}
