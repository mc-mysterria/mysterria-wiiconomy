package dev.ua.ikeepcalm.wiic.commands;

import com.google.gson.JsonObject;
import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.domain.money.model.LedgerLine;
import dev.ua.ikeepcalm.wiic.domain.money.service.MintBook;
import dev.ua.ikeepcalm.wiic.domain.money.service.MoneyLedger;
import dev.ua.ikeepcalm.wiic.domain.money.service.ReconciliationService;
import dev.ua.ikeepcalm.wiic.domain.money.service.WeeklyReportService;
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

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Staff ledger inspection and hold management command: {@code /ledger}.
 */
public class LedgerCommand implements CommandExecutor, TabCompleter {

    private final WIIC plugin;

    public LedgerCommand(WIIC plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission("wiic.ledger")) {
            sender.sendMessage(Component.text("You don't have permission to read the ledger.", NamedTextColor.RED));
            return true;
        }
        if (plugin.getLedger() == null) {
            sender.sendMessage(Component.text("Money ledger is not running.", NamedTextColor.RED));
            return true;
        }
        if (args.length == 0) {
            sendUsage(sender);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "player" -> handlePlayer(sender, args);
            case "mark" -> handleMark(sender, args);
            case "today" -> handleSummary(sender, 1);
            case "week" -> handleSummary(sender, 7);
            case "alerts" -> handleAlerts(sender, args);
            case "release" -> handleRelease(sender, args);
            case "keep" -> handleKeep(sender, args);
            case "hold" -> handleHoldPlayer(sender, args, true);
            case "unhold" -> handleHoldPlayer(sender, args, false);
            case "reconcile" -> handleReconcile(sender);
            case "report" -> handleReport(sender);
            default -> sendUsage(sender);
        }
        return true;
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage(Component.text(
                "Usage: /ledger <player <name> [days]|mark <mark>|today|week|alerts|release <hold>|keep <hold>|hold <player>|unhold <player>|reconcile|report>",
                NamedTextColor.YELLOW));
    }

    private boolean requireAdmin(CommandSender sender) {
        if (!sender.hasPermission("wiic.ledger.admin")) {
            sender.sendMessage(Component.text("This action requires wiic.ledger.admin.", NamedTextColor.RED));
            return false;
        }
        return true;
    }

    private void handlePlayer(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(Component.text("Usage: /ledger player <name> [days]", NamedTextColor.YELLOW));
            return;
        }
        int days = 7;
        if (args.length >= 3) {
            try {
                days = Math.clamp(Integer.parseInt(args[2]), 1, 90);
            } catch (NumberFormatException e) {
                sender.sendMessage(Component.text("Days must be a number (1-90).", NamedTextColor.RED));
                return;
            }
        }
        String query = args[1];
        UUID targetUuid = resolveUuid(query);
        int finalDays = days;
        MoneyLedger ledger = plugin.getLedger();

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            List<JsonObject> rows = ledger.readRange(today.minusDays(finalDays - 1L), today);
            List<JsonObject> matches = new ArrayList<>();
            for (JsonObject row : rows) {
                String acct = MoneyLedger.stringField(row, "acct");
                String name = MoneyLedger.stringField(row, "name");
                boolean hit = (targetUuid != null && targetUuid.toString().equals(acct))
                        || (name != null && name.equalsIgnoreCase(query));
                if (hit) matches.add(row);
            }
            Collections.reverse(matches);
            List<String> out = new ArrayList<>();
            out.add("Ledger for " + query + " (last " + finalDays + "d, showing "
                    + Math.min(25, matches.size()) + " of " + matches.size() + "):");
            for (int i = 0; i < Math.min(25, matches.size()); i++) {
                JsonObject r = matches.get(i);
                String t = MoneyLedger.stringField(r, "t");
                String shortTime = t != null && t.length() >= 19 ? t.substring(5, 19).replace('T', ' ') : "?";
                String kind = MoneyLedger.stringField(r, "kind");
                String reason = MoneyLedger.stringField(r, "reason");
                String src = MoneyLedger.stringField(r, "src");
                String why = reason != null ? reason : (src != null ? src : "");
                if ("WALLET".equals(kind)) {
                    double delta = MoneyLedger.doubleField(r, "delta", 0);
                    double after = MoneyLedger.doubleField(r, "after", 0);
                    out.add(String.format("  [%s] %+.0fc (bal %.0fc) %s", shortTime, delta, after, why));
                } else {
                    String msg = MoneyLedger.stringField(r, "msg");
                    out.add("  [" + shortTime + "] " + kind + " " + why + (msg != null ? " " + msg : ""));
                }
            }
            sendLines(sender, out, NamedTextColor.GOLD);
        });
    }

    private void handleMark(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(Component.text("Usage: /ledger mark <mark>", NamedTextColor.YELLOW));
            return;
        }
        MintBook mintBook = plugin.getMintBook();
        if (mintBook == null) {
            sender.sendMessage(Component.text("MintBook is not available.", NamedTextColor.RED));
            return;
        }
        String markId = args[1];
        MintBook.Mark mark = mintBook.mark(markId);
        if (mark == null) {
            sender.sendMessage(Component.text("Unknown mint mark: " + markId, NamedTextColor.RED));
            return;
        }
        sender.sendMessage(Component.text("Mark " + mark.mark + " (" + mark.type + ", " + mark.day + "):", NamedTextColor.GOLD));
        sender.sendMessage(Component.text("  Minted by: " + (mark.ownerName != null ? mark.ownerName : mark.owner)
                + " | minted: " + mark.minted + " | burned: " + mark.burned
                + " | out: " + mark.out() + " | held: " + mark.held, NamedTextColor.YELLOW));

        MoneyLedger ledger = plugin.getLedger();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            List<JsonObject> rows = ledger.readRange(today.minusDays(14), today);
            List<String> lines = new ArrayList<>();
            for (int i = rows.size() - 1; i >= 0 && lines.size() < 15; i--) {
                JsonObject r = rows.get(i);
                if (!r.has("coin") || !r.get("coin").isJsonObject()) continue;
                JsonObject coin = r.getAsJsonObject("coin");
                if (!markId.equalsIgnoreCase(MoneyLedger.stringField(coin, "mark"))) continue;
                String t = MoneyLedger.stringField(r, "t");
                String shortTime = t != null && t.length() >= 19 ? t.substring(5, 19).replace('T', ' ') : "?";
                lines.add("  [" + shortTime + "] " + MoneyLedger.stringField(r, "kind")
                        + " x" + MoneyLedger.longField(coin, "count", 0)
                        + " by " + MoneyLedger.stringField(r, "name")
                        + " (" + MoneyLedger.stringField(r, "reason") + ")");
            }
            if (!lines.isEmpty()) sendLines(sender, lines, NamedTextColor.GRAY);
        });
    }

    private void handleSummary(CommandSender sender, int days) {
        WeeklyReportService report = plugin.getWeeklyReport();
        if (report == null) {
            sender.sendMessage(Component.text("Report service is not available.", NamedTextColor.RED));
            return;
        }
        report.generateAndPost(days, false).thenAccept(lines -> sendLines(sender, lines, NamedTextColor.GOLD));
    }

    private void handleAlerts(CommandSender sender, String[] args) {
        MintBook mintBook = plugin.getMintBook();
        List<String> header = new ArrayList<>();
        if (mintBook != null) {
            List<MintBook.Hold> open = mintBook.holds(true);
            header.add("Open coin holds: " + open.size());
            for (MintBook.Hold hold : open) {
                header.add("  [" + hold.id + "] " + hold.playerName + ": " + hold.count + " " + hold.type
                        + " (" + hold.value + " c, mark=" + hold.mark + ", why=" + hold.why + ")");
            }
        }
        sendLines(sender, header, NamedTextColor.YELLOW);

        int days = 3;
        if (args.length >= 2) {
            try {
                days = Math.clamp(Integer.parseInt(args[1]), 1, 30);
            } catch (NumberFormatException ignored) {
            }
        }
        int finalDays = days;
        MoneyLedger ledger = plugin.getLedger();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            List<JsonObject> rows = ledger.readRange(today.minusDays(finalDays - 1L), today);
            List<String> alerts = new ArrayList<>();
            for (int i = rows.size() - 1; i >= 0 && alerts.size() < 20; i--) {
                JsonObject r = rows.get(i);
                if (!"ALERT".equals(MoneyLedger.stringField(r, "kind"))) continue;
                String t = MoneyLedger.stringField(r, "t");
                String shortTime = t != null && t.length() >= 19 ? t.substring(5, 19).replace('T', ' ') : "?";
                alerts.add("  [" + shortTime + "] [" + MoneyLedger.stringField(r, "type") + "] "
                        + MoneyLedger.stringField(r, "msg"));
            }
            if (alerts.isEmpty()) {
                alerts.add("No ledger alerts in the last " + finalDays + " day(s).");
            } else {
                alerts.add(0, "Recent alerts (last " + finalDays + "d):");
            }
            sendLines(sender, alerts, NamedTextColor.RED);
        });
    }

    private void handleRelease(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) return;
        if (args.length < 2) {
            sender.sendMessage(Component.text("Usage: /ledger release <holdId>", NamedTextColor.YELLOW));
            return;
        }
        if (plugin.getMintBook() == null) return;
        // One at a time with /ledger keep, so two staff members can't both settle the same hold.
        plugin.getMoneyLane().execute(() -> release(sender, args[1], actorOf(sender)));
    }

    private void release(CommandSender sender, String holdId, String actor) {
        MintBook mintBook = plugin.getMintBook();
        MintBook.Hold hold = mintBook.hold(holdId);
        if (hold == null || !"open".equals(hold.status)) {
            sendLines(sender, List.of("No open hold with id: " + holdId), NamedTextColor.RED);
            return;
        }
        UUID playerUuid = hold.player != null ? UUID.fromString(hold.player) : null;
        if (playerUuid != null && hold.value > 0) {
            MoneyLedger.tag("wiic:hold_release", "hold:" + hold.id, actor, "ledger release " + hold.id);
            boolean ok = VaultUtil.deposit(playerUuid, hold.value);
            MoneyLedger.clearTag();
            if (!ok) {
                sendLines(sender, List.of("Wallet credit failed for " + hold.playerName + ", so hold " + hold.id
                        + " stays open. Check their balance before trying again."), NamedTextColor.RED);
                return;
            }
        }
        mintBook.markReleased(hold.id, actor);
        if (playerUuid != null && !mintBook.hasOpenHoldFor(playerUuid)) {
            mintBook.clearPlayerHold(playerUuid);
        }
        mintBook.awaitSaved();
        plugin.getLedger().write(LedgerLine.of(LedgerLine.Kind.ADMIN)
                .t(Instant.now())
                .account(playerUuid)
                .name(hold.playerName)
                .actor(actor)
                .field("hold", hold.id)
                .msg("released hold " + hold.id + " (" + hold.value + " c)"));
        sendLines(sender, List.of("Released hold " + hold.id + " and credited "
                + hold.value + " c to " + hold.playerName + "."), NamedTextColor.GREEN);
    }

    private void handleKeep(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) return;
        if (args.length < 2) {
            sender.sendMessage(Component.text("Usage: /ledger keep <holdId>", NamedTextColor.YELLOW));
            return;
        }
        if (plugin.getMintBook() == null) return;
        plugin.getMoneyLane().execute(() -> keep(sender, args[1], actorOf(sender)));
    }

    private void keep(CommandSender sender, String holdId, String actor) {
        MintBook mintBook = plugin.getMintBook();
        MintBook.Hold hold = mintBook.hold(holdId);
        if (hold == null || !"open".equals(hold.status)) {
            sendLines(sender, List.of("No open hold with id: " + holdId), NamedTextColor.RED);
            return;
        }
        if (!mintBook.markKept(hold.id, actor)) {
            sendLines(sender, List.of("Could not keep hold " + hold.id), NamedTextColor.RED);
            return;
        }
        UUID playerUuid = hold.player != null ? UUID.fromString(hold.player) : null;
        plugin.getLedger().write(LedgerLine.of(LedgerLine.Kind.ADMIN)
                .t(Instant.now())
                .account(playerUuid)
                .name(hold.playerName)
                .actor(actor)
                .field("hold", hold.id)
                .msg("kept (confiscated) hold " + hold.id + " (" + hold.value + " c)"));
        sendLines(sender, List.of("Marked hold " + hold.id + " as kept (confiscated). Use /ledger unhold "
                + hold.playerName + " when ready to lift their player hold."), NamedTextColor.GREEN);
    }

    private void handleHoldPlayer(CommandSender sender, String[] args, boolean hold) {
        if (!requireAdmin(sender)) return;
        if (args.length < 2) {
            sender.sendMessage(Component.text("Usage: /ledger " + (hold ? "hold" : "unhold") + " <player>", NamedTextColor.YELLOW));
            return;
        }
        MintBook mintBook = plugin.getMintBook();
        if (mintBook == null) return;
        UUID uuid = resolveUuid(args[1]);
        if (uuid == null) {
            sender.sendMessage(Component.text("Unknown player: " + args[1], NamedTextColor.RED));
            return;
        }
        boolean changed = hold ? mintBook.holdPlayer(uuid) : mintBook.clearPlayerHold(uuid);
        String actor = actorOf(sender);
        plugin.getLedger().write(LedgerLine.of(LedgerLine.Kind.ADMIN)
                .t(Instant.now())
                .account(uuid)
                .name(args[1])
                .actor(actor)
                .msg(hold ? "player placed on hold" : "player hold cleared"));
        sender.sendMessage(Component.text(changed
                ? (hold ? "Placed " + args[1] + " on coin/pay hold." : "Cleared coin/pay hold for " + args[1] + ".")
                : "No change for " + args[1] + ".", NamedTextColor.GREEN));
    }

    private void handleReconcile(CommandSender sender) {
        if (!requireAdmin(sender)) return;
        ReconciliationService reconcile = plugin.getReconciliation();
        if (reconcile == null) {
            sender.sendMessage(Component.text("Reconciliation service is not available.", NamedTextColor.RED));
            return;
        }
        sender.sendMessage(Component.text("Running reconciliation...", NamedTextColor.YELLOW));
        reconcile.reconcile(false).thenAccept(result ->
                sendLines(sender, result.formatLines(), result.ok() ? NamedTextColor.GREEN : NamedTextColor.RED));
    }

    private void handleReport(CommandSender sender) {
        if (!requireAdmin(sender)) return;
        WeeklyReportService report = plugin.getWeeklyReport();
        if (report == null) return;
        report.generateAndPost(7, true).thenAccept(lines -> {
            sendLines(sender, lines, NamedTextColor.GOLD);
            Bukkit.getScheduler().runTask(plugin, () ->
                    sender.sendMessage(Component.text("Saved weekly report to plugins/WIIC/ledger/reports/.", NamedTextColor.GREEN)));
        });
    }

    private UUID resolveUuid(String input) {
        Player online = Bukkit.getPlayerExact(input);
        if (online != null) return online.getUniqueId();
        UUID fromLedger = plugin.getLedger().resolveUuid(input);
        if (fromLedger != null) return fromLedger;
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(input);
        return cached != null ? cached.getUniqueId() : null;
    }

    private static String actorOf(CommandSender sender) {
        if (sender instanceof Player p) return "staff:" + p.getUniqueId() + " " + p.getName();
        return "console";
    }

    private void sendLines(CommandSender sender, List<String> lines, NamedTextColor color) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (String line : lines) {
                sender.sendMessage(Component.text(line, color));
            }
        });
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            return Arrays.asList("player", "mark", "today", "week", "alerts",
                    "release", "keep", "hold", "unhold", "reconcile", "report");
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if ("player".equals(sub) || "hold".equals(sub) || "unhold".equals(sub)) {
                List<String> names = new ArrayList<>();
                for (Player p : Bukkit.getOnlinePlayers()) names.add(p.getName());
                return names;
            }
            if (("release".equals(sub) || "keep".equals(sub)) && plugin.getMintBook() != null) {
                List<String> ids = new ArrayList<>();
                for (MintBook.Hold h : plugin.getMintBook().holds(true)) ids.add(h.id);
                return ids;
            }
        }
        return List.of();
    }
}
