package dev.ua.ikeepcalm.wiic.domain.wallet.services;

import dev.ua.ikeepcalm.wiic.WIIC;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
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
import java.util.HexFormat;

/**
 * Tracks daily ore-appraiser sales per player AND per hashed IP address so multiple
 * accounts on the same connection share the daily cap (the lower remaining allowance wins).
 */
public class SoldItemsManager {
    private final WIIC plugin;
    private final File soldItemsFile;
    private final FileConfiguration soldItemsConfig;

    public SoldItemsManager(WIIC plugin) {
        this.plugin = plugin;
        soldItemsFile = new File(plugin.getDataFolder(), "sold-items.yml");
        if (!soldItemsFile.exists()) {
            soldItemsFile.getParentFile().mkdirs();
            plugin.saveResource("sold-items.yml", false);
        }
        soldItemsConfig = YamlConfiguration.loadConfiguration(soldItemsFile);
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

    public synchronized void setSoldValue(Player player, int value) {
        int clamped = Math.max(0, value);
        String currentDate = getCurrentDate();
        setBucketValue(player.getUniqueId().toString(), currentDate, clamped);
        String ipBucket = ipKey(player);
        if (ipBucket != null) {
            setBucketValue(ipBucket, currentDate, clamped);
        }
        saveSoldItems();
    }

    /**
     * Adds to today's tally for both the account and its hashed IP bucket as one
     * indivisible step, and reports the higher of the two totals.
     */
    public synchronized int addSoldValue(Player player, int delta) {
        String currentDate = getCurrentDate();
        String playerKey = player.getUniqueId().toString();
        int playerUpdated = Math.max(0, getBucketValue(playerKey, currentDate) + delta);
        setBucketValue(playerKey, currentDate, playerUpdated);

        int effective = playerUpdated;
        String ipBucket = ipKey(player);
        if (ipBucket != null) {
            int ipUpdated = Math.max(0, getBucketValue(ipBucket, currentDate) + delta);
            setBucketValue(ipBucket, currentDate, ipUpdated);
            effective = Math.max(effective, ipUpdated);
        }
        saveSoldItems();
        return effective;
    }

    public synchronized boolean tryReserve(Player player, int value) {
        if (value <= 0) return false;
        if (value > getAvailableSellingAmount(player)) return false;
        addSoldValue(player, value);
        return true;
    }

    public synchronized int getSoldValue(Player player) {
        String currentDate = getCurrentDate();
        int playerSold = getBucketValue(player.getUniqueId().toString(), currentDate);
        String ipBucket = ipKey(player);
        int ipSold = ipBucket != null ? getBucketValue(ipBucket, currentDate) : 0;
        return Math.max(playerSold, ipSold);
    }

    public synchronized int getAvailableSellingAmount(Player player) {
        int limit = plugin.getConfig().getInt("daily-limit", 384);
        return Math.max(0, limit - getSoldValue(player));
    }

    private int getBucketValue(String key, String currentDate) {
        return soldItemsConfig.getInt(key + "." + currentDate, 0);
    }

    private void setBucketValue(String key, String currentDate, int value) {
        ConfigurationSection section = soldItemsConfig.getConfigurationSection(key);
        if (section != null) {
            for (String date : section.getKeys(false)) {
                if (!date.equals(currentDate)) {
                    section.set(date, null);
                }
            }
            section.set(currentDate, value);
        } else {
            soldItemsConfig.set(key + "." + currentDate, value);
        }
    }

    private void saveSoldItems() {
        try {
            soldItemsConfig.save(soldItemsFile);
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to save sold-items.yml: " + e.getMessage());
        }
    }

    private String getCurrentDate() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }
}
