package dev.ua.ikeepcalm.wiic.utils;

import dev.ua.ikeepcalm.wiic.WIIC;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * Per-player transaction log writer.
 *
 * <p>Each player's economy events (deposits, withdrawals, sells, failures) are appended
 * to {@code <data-folder>/logs/<player-name>.log} so staff can audit a player's history
 * if they report missing balance. Lines are timestamped and include the UUID so renames
 * don't break the trail.
 *
 * <p>One thread writes the lines in order. All writes are best-effort: I/O failures are logged to the plugin logger and do not
 * affect the in-game transaction.
 */
public class TransactionLogger {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(task -> new Thread(task, "WIIC-Audit"));

    private TransactionLogger() {}

    public static void logDeposit(Player player, ItemStack item, long coppets, boolean success) {
        write(player, String.format(
                "DEPOSIT  %-18s x%-3d -> %d coppets   %s",
                describe(item), item.getAmount(), coppets, success ? "OK" : "FAILED"));
    }

    public static void logWithdraw(Player player, ItemStack item, long coppets, boolean success) {
        write(player, String.format(
                "WITHDRAW %-18s x%-3d <- %d coppets   %s",
                describe(item), item.getAmount(), coppets, success ? "OK" : "FAILED"));
    }

    public static void logSell(Player player, ItemStack item, int coppets, boolean success) {
        write(player, String.format(
                "SELL     %-18s x%-3d -> %d coppets   %s",
                item.getType().name().toLowerCase(), item.getAmount(), coppets, success ? "OK" : "FAILED"));
    }

    /** Logs a {@code /shop} purchase — the coppets spent here are destroyed, not deposited anywhere. */
    public static void logPurchase(Player player, Material material, int amount, long coppets, double marketIndex, boolean success) {
        write(player, String.format(
                "PURCHASE %-18s x%-5d <- %d coppets   index=%.3f   %s",
                material.name().toLowerCase(), amount, coppets, marketIndex, success ? "OK" : "FAILED"));
    }

    public static void logShardPurchase(Player player, Material material, int amount, long shards, double marketIndex) {
        write(player, String.format(
                "PURCHASE %-18s x%-5d <- %d energy shards   index=%.3f   OK",
                material.name().toLowerCase(), amount, shards, marketIndex));
    }

    public static void logBalance(Player player, BigDecimal balance, String note) {
        write(player, String.format("BALANCE  %s coppets (%s)", balance.toPlainString(), note));
    }

    public static void logNote(Player player, String note) {
        write(player, "NOTE     " + note);
    }

    private static String describe(ItemStack item) {
        String type = ItemUtil.getType(item);
        return type != null ? type : item.getType().name().toLowerCase();
    }

    private static void write(Player player, String body) {
        UUID id = player.getUniqueId();
        String name = player.getName();
        String line = String.format("[%s] [%s] %s%n", LocalDateTime.now().format(TS), id, body);
        try {
            WRITER.execute(() -> append(name, line));
        } catch (RejectedExecutionException stopped) {
            append(name, line);
        }
    }

    /** For onDisable: writes what is still queued. */
    public static void stop() {
        WRITER.shutdown();
        try {
            WRITER.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void append(String name, String line) {
        try {
            Path dir = WIIC.INSTANCE.getDataFolder().toPath().resolve("logs");
            Files.createDirectories(dir);
            Path file = dir.resolve(name + ".log");
            Files.writeString(file, line, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            WIIC.INSTANCE.getLogger().warning("Failed to write transaction log for " + name + ": " + e.getMessage());
        }
    }
}
