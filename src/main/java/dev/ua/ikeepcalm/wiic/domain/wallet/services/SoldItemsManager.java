package dev.ua.ikeepcalm.wiic.domain.wallet.services;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.utils.FileUtil;
import dev.ua.ikeepcalm.wiic.utils.LatestWrite;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

/**
 * Tracks daily ore-appraiser sales per player AND per hashed IP address so multiple
 * accounts on the same connection share the daily cap (the lower remaining allowance wins).
 */
public class SoldItemsManager {
    private final WIIC plugin;
    private final File soldItemsFile;
    private final LatestWrite writer = new LatestWrite();
    /** Coppets sold on {@link #day}, by account and by hashed address. */
    private final Map<String, Integer> sold = new HashMap<>();
    private String day = getCurrentDate();

    public SoldItemsManager(WIIC plugin) {
        this.plugin = plugin;
        soldItemsFile = new File(plugin.getDataFolder(), "sold-items.yml");
        if (!soldItemsFile.exists()) {
            soldItemsFile.getParentFile().mkdirs();
            plugin.saveResource("sold-items.yml", false);
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(soldItemsFile);
        for (String key : yaml.getKeys(false)) {
            int value = yaml.getInt(key + "." + day, 0);
            if (value > 0) sold.put(key, value);
        }
    }

    /** Stable privacy-preserving bucket key for an IP address. */
    public static String hashIp(String ip) {
        if (ip == null || ip.isBlank()) return null;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(("wiic-ore-ip|" + ip.trim()).getBytes(StandardCharsets.UTF_8));
            return "ip_" + HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (NoSuchAlgorithmException e) {
            return "ip_" + Integer.toHexString(ip.hashCode());
        }
    }

    private static String ipKey(Player player) {
        if (player == null) return null;
        InetSocketAddress addr = player.getAddress();
        if (addr == null || addr.getAddress() == null) return null;
        return hashIp(addr.getAddress().getHostAddress());
    }

    /**
     * Adds to today's tally for both the account and its hashed IP bucket as one
     * indivisible step, and reports the higher of the two totals.
     */
    public synchronized int addSoldValue(Player player, int delta) {
        Map<String, Integer> today = today();
        String playerKey = player.getUniqueId().toString();
        int playerUpdated = Math.max(0, today.getOrDefault(playerKey, 0) + delta);
        today.put(playerKey, playerUpdated);

        int effective = playerUpdated;
        String ipBucket = ipKey(player);
        if (ipBucket != null) {
            int ipUpdated = Math.max(0, today.getOrDefault(ipBucket, 0) + delta);
            today.put(ipBucket, ipUpdated);
            effective = Math.max(effective, ipUpdated);
        }
        writer.submit(this::write);
        return effective;
    }

    /** Waits until the new tally is on disk, so never call it on the main thread. */
    public boolean tryReserve(Player player, int value) {
        synchronized (this) {
            if (value <= 0) return false;
            if (value > getAvailableSellingAmount(player)) return false;
            addSoldValue(player, value);
        }
        writer.await();
        return true;
    }

    public synchronized int getSoldValue(Player player) {
        Map<String, Integer> today = today();
        int playerSold = today.getOrDefault(player.getUniqueId().toString(), 0);
        String ipBucket = ipKey(player);
        int ipSold = ipBucket != null ? today.getOrDefault(ipBucket, 0) : 0;
        return Math.max(playerSold, ipSold);
    }

    public synchronized int getAvailableSellingAmount(Player player) {
        int limit = plugin.getConfig().getInt("daily-limit", 384);
        return Math.max(0, limit - getSoldValue(player));
    }

    private Map<String, Integer> today() {
        String now = getCurrentDate();
        if (!now.equals(day)) {
            day = now;
            sold.clear();
        }
        return sold;
    }

    private boolean write() {
        Map<String, Integer> copy;
        String date;
        synchronized (this) {
            copy = new HashMap<>(today());
            date = day;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        copy.forEach((key, value) -> yaml.set(key + "." + date, value));
        try {
            FileUtil.writeAtomically(soldItemsFile.toPath(), yaml.saveToString());
            return true;
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to save sold-items.yml: " + e.getMessage());
            return false;
        }
    }

    private String getCurrentDate() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }
}
