package dev.ua.ikeepcalm.wiic.commands;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.domain.money.service.MintBook;
import dev.ua.ikeepcalm.wiic.domain.money.service.MoneyLedger;
import dev.ua.ikeepcalm.wiic.utils.VaultUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Player-to-player payment command: {@code /pay <player> <amount>}.
 *
 * <p>Whole coppets only. Charges a deleted percentage fee (rounded up, minimum 1 c)
 * on top of the transfer amount, requires a repeat confirmation above the threshold
 * (default 1 Verl d'Or = 4096 c), and records both sides plus the fee under one
 * shared ledger {@code ref}.
 */
public class PayCommand implements CommandExecutor, TabCompleter {

    private static final long CONFIRM_WINDOW_MS = 30_000L;

    private record PendingConfirm(UUID target, String targetName, long amount, long fee, long expiresAt) {
    }

    private final WIIC plugin;
    private final Map<UUID, PendingConfirm> pending = new ConcurrentHashMap<>();

    public PayCommand(WIIC plugin) {
        this.plugin = plugin;
    }

    /** Computes the deleted payment fee in whole coppets (ceiling of percent, at least feeMin). */
    public static long computeFee(long amount, double feePercent, long feeMin) {
        if (amount <= 0) return 0;
        long pctFee = feePercent <= 0 ? 0 : (long) Math.ceil(amount * (feePercent / 100.0));
        return Math.max(Math.max(0, feeMin), pctFee);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player payer)) {
            sender.sendMessage(Component.text("Only players can use /pay.", NamedTextColor.RED));
            return true;
        }
        if (!payer.hasPermission("wiic.pay")) {
            payer.sendMessage(Component.text("You don't have permission to use /pay.", NamedTextColor.RED));
            return true;
        }
        if (args.length != 2) {
            payer.sendMessage(Component.text("Usage: /pay <player> <amount>", NamedTextColor.YELLOW));
            return true;
        }

        MintBook mintBook = plugin.getMintBook();
        if (mintBook != null && mintBook.isPlayerHeld(payer.getUniqueId())) {
            payer.sendMessage(Component.text("Your payments are currently on hold while staff review a coin hold.", NamedTextColor.RED));
            return true;
        }

        String rawAmount = args[1].trim();
        if (rawAmount.contains(".") || rawAmount.contains(",")) {
            payer.sendMessage(Component.text("Amount must be a whole number of coppets.", NamedTextColor.RED));
            return true;
        }
        long amount;
        try {
            amount = Long.parseLong(rawAmount);
        } catch (NumberFormatException e) {
            payer.sendMessage(Component.text("Amount must be a whole number of coppets.", NamedTextColor.RED));
            return true;
        }
        if (amount < 1) {
            payer.sendMessage(Component.text("Amount must be at least 1 coppet.", NamedTextColor.RED));
            return true;
        }

        Player online = Bukkit.getPlayerExact(args[0]);
        ResolvedTarget present = online == null ? null : new ResolvedTarget(online.getUniqueId(), online.getName());
        OfflinePlayer cached = present == null ? Bukkit.getOfflinePlayerIfCached(args[0]) : null;
        plugin.getMoneyLane().execute(() -> {
            ResolvedTarget target = present != null ? present : resolveOffline(args[0], cached);
            Component reply = target == null
                    ? Component.text("Player not found: " + args[0], NamedTextColor.RED)
                    : pay(payer, target, amount);
            Bukkit.getScheduler().runTask(plugin, () -> payer.sendMessage(reply));
        });
        return true;
    }

    /** Runs on the money lane, so one payment is over before the next one reads a balance. */
    private Component pay(Player payer, ResolvedTarget target, long amount) {
        if (target.uuid().equals(payer.getUniqueId())) {
            return Component.text("You cannot pay yourself.", NamedTextColor.RED);
        }

        double feePercent = plugin.getConfig().getDouble("pay.fee-percent", 2.0);
        long feeMin = plugin.getConfig().getLong("pay.fee-min", 1L);
        long fee = computeFee(amount, feePercent, feeMin);
        long total;
        try {
            total = Math.addExact(amount, fee);
        } catch (ArithmeticException overflow) {
            return Component.text("That amount is too large.", NamedTextColor.RED);
        }

        BigDecimal balance = VaultUtil.balance(payer.getUniqueId());
        if (balance == null || balance.compareTo(BigDecimal.valueOf(total)) < 0) {
            return Component.text("Not enough coppets. You need " + total + " c ("
                    + amount + " c + " + fee + " c fee).", NamedTextColor.RED);
        }

        long confirmThreshold = plugin.getConfig().getLong("pay.confirm-threshold", 4096L);
        if (amount > confirmThreshold) {
            long now = System.currentTimeMillis();
            PendingConfirm existing = pending.get(payer.getUniqueId());
            if (existing == null || now > existing.expiresAt()
                    || !existing.target().equals(target.uuid())
                    || existing.amount() != amount
                    || existing.fee() != fee) {
                pending.put(payer.getUniqueId(), new PendingConfirm(
                        target.uuid(), target.name(), amount, fee, now + CONFIRM_WINDOW_MS));
                return Component.text("Confirm payment of " + amount + " c to " + target.name()
                        + " (plus " + fee + " c fee, total " + total + " c): run /pay "
                        + target.name() + " " + amount + " again within 30 seconds.", NamedTextColor.YELLOW);
            }
            pending.remove(payer.getUniqueId());
        }

        String ref = "pay:" + UUID.randomUUID().toString().substring(0, 8);

        MoneyLedger.tag("wiic:pay", ref, "self", null);
        VaultUtil.Payment principalResult = VaultUtil.withdrawChecked(payer.getUniqueId(), amount, "pay-principal " + ref);
        MoneyLedger.clearTag();
        if (!principalResult.succeeded()) {
            return Component.text(principalResult == VaultUtil.Payment.INDETERMINATE
                    ? "Payment status uncertain. Check your balance before trying again."
                    : "Payment failed: could not withdraw funds.", NamedTextColor.RED);
        }

        if (fee > 0) {
            MoneyLedger.tag("wiic:pay_fee", ref, "self", null);
            VaultUtil.Payment feeResult = VaultUtil.withdrawChecked(payer.getUniqueId(), fee, "pay-fee " + ref);
            MoneyLedger.clearTag();
            if (!feeResult.succeeded()) {
                if (feeResult == VaultUtil.Payment.FAILED) {
                    MoneyLedger.tag("wiic:pay_refund", ref, "self", null);
                    VaultUtil.depositChecked(payer.getUniqueId(), amount, "pay-refund-fee-fail " + ref);
                    MoneyLedger.clearTag();
                }
                return Component.text("Payment failed while charging the transfer fee.", NamedTextColor.RED);
            }
        }

        MoneyLedger.tag("wiic:pay", ref, "self", null);
        VaultUtil.Payment creditResult = VaultUtil.depositChecked(target.uuid(), amount, "pay-credit " + ref);
        MoneyLedger.clearTag();
        if (!creditResult.succeeded()) {
            if (creditResult == VaultUtil.Payment.FAILED) {
                MoneyLedger.tag("wiic:pay_refund", ref, "self", null);
                VaultUtil.Payment refunded = VaultUtil.depositChecked(payer.getUniqueId(), total, "pay-refund-credit-fail " + ref);
                MoneyLedger.clearTag();
                if (!refunded.succeeded()) {
                    plugin.getLogger().severe("OWED: " + total + " c to " + payer.getName()
                            + " (" + payer.getUniqueId() + ") after failed /pay " + ref);
                }
            }
            return Component.text("Payment could not be delivered to " + target.name() + ".", NamedTextColor.RED);
        }

        Bukkit.getScheduler().runTask(plugin, () -> {
            Player onlineTarget = Bukkit.getPlayer(target.uuid());
            if (onlineTarget != null && onlineTarget.isOnline()) {
                onlineTarget.sendMessage(Component.text("Received " + amount + " c from " + payer.getName() + ".", NamedTextColor.GOLD));
                recordIfSameIp(payer, onlineTarget, amount, ref);
            }
        });
        return Component.text("Paid " + amount + " c to " + target.name()
                + " (fee: " + fee + " c, total: " + total + " c).", NamedTextColor.GREEN);
    }

    private record ResolvedTarget(UUID uuid, String name) {
    }

    /** Reads the player's file, so not on the main thread. */
    private ResolvedTarget resolveOffline(String input, OfflinePlayer cached) {
        // The server knows who has a name now, the ledger also remembers who had it before.
        if (cached != null && (cached.hasPlayedBefore() || cached.isOnline())) {
            String name = cached.getName() != null ? cached.getName() : input;
            return new ResolvedTarget(cached.getUniqueId(), name);
        }

        MoneyLedger ledger = plugin.getLedger();
        UUID known = ledger == null ? null : ledger.resolveUuid(input);
        if (known == null) return null;
        String name = ledger.resolveName(known);
        return new ResolvedTarget(known, name != null ? name : input);
    }

    private void recordIfSameIp(Player payer, Player receiver, long amount, String ref) {
        InetSocketAddress a = payer.getAddress();
        InetSocketAddress b = receiver.getAddress();
        if (a == null || b == null || a.getAddress() == null || b.getAddress() == null) return;
        if (!a.getAddress().getHostAddress().equals(b.getAddress().getHostAddress())) return;

        MoneyLedger ledger = plugin.getLedger();
        if (ledger == null) return;
        Path file = ledger.folder().resolve("same-ip-pay.log");
        String entry = Instant.now() + " " + payer.getName() + " -> " + receiver.getName()
                + " " + amount + "c (" + ref + ")\n";
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                Files.createDirectories(file.getParent());
                Files.writeString(file, entry, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException ignored) {
            }
        });
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> names = new ArrayList<>();
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (sender instanceof Player p && online.getUniqueId().equals(p.getUniqueId())) continue;
                if (online.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    names.add(online.getName());
                }
            }
            return names;
        }
        return List.of();
    }
}
