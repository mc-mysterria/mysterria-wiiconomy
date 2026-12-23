package dev.ua.ikeepcalm.wiic.domain.money.service;

import com.google.gson.JsonObject;
import dev.ua.ikeepcalm.wiic.WIIC;
import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

/**
 * Generates the weekly (Monday) economy report from the money ledger:
 * inflows and outflows by plugin/reason, in/out ratio, supply and coins out,
 * top 10 earners, staff money actions, /pay volume and fees, alerts, and
 * same-connection /pay pairs.
 */
public class WeeklyReportService {

    private final WIIC plugin;
    private BukkitTask weeklyTask;

    public WeeklyReportService(WIIC plugin) {
        this.plugin = plugin;
    }

    public void start() {
        stop();
        scheduleNextMonday();
    }

    public void stop() {
        if (weeklyTask != null) {
            weeklyTask.cancel();
            weeklyTask = null;
        }
    }

    private void scheduleNextMonday() {
        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        ZonedDateTime next = now.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                .toLocalDate().atTime(0, 15).atZone(ZoneOffset.UTC);
        long delaySeconds = Math.max(60, Duration.between(now, next).getSeconds());
        weeklyTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            generateAndPost(7, true).whenComplete((r, err) -> {
                if (plugin.isEnabled()) {
                    Bukkit.getScheduler().runTask(plugin, this::scheduleNextMonday);
                }
            });
        }, delaySeconds * 20L);
    }

    public CompletableFuture<List<String>> generateAndPost(int days, boolean saveAndPost) {
        return CompletableFuture.supplyAsync(() -> {
            MoneyLedger ledger = plugin.getLedger();
            if (ledger == null) return List.of("Money ledger is not running.");

            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            LocalDate from = today.minusDays(Math.max(1, days) - 1L);
            List<JsonObject> rows = ledger.readRange(from, today);

            Map<String, double[]> byReason = new TreeMap<>();
            Map<String, Double> earnerTotal = new HashMap<>();
            Map<String, Map<String, Double>> earnerSources = new HashMap<>();
            List<String> staffActions = new ArrayList<>();
            List<String> alertLines = new ArrayList<>();
            long payCount = 0;
            double payVolume = 0;
            double payFees = 0;
            double totalIn = 0;
            double totalOut = 0;

            for (JsonObject row : rows) {
                String kind = MoneyLedger.stringField(row, "kind");
                if ("ALERT".equals(kind)) {
                    String type = MoneyLedger.stringField(row, "type");
                    String msg = MoneyLedger.stringField(row, "msg");
                    alertLines.add("[" + (type != null ? type : "ALERT") + "] " + (msg != null ? msg : ""));
                    continue;
                }
                if (!"WALLET".equals(kind) || !MoneyLedger.hasField(row, "delta")) continue;

                double delta = MoneyLedger.doubleField(row, "delta", 0);
                String reason = MoneyLedger.stringField(row, "reason");
                String src = MoneyLedger.stringField(row, "src");
                String key = reason != null ? reason : (src != null ? src : "server");
                String actor = MoneyLedger.stringField(row, "actor");
                String cmd = MoneyLedger.stringField(row, "cmd");
                String name = MoneyLedger.stringField(row, "name");
                String acct = MoneyLedger.stringField(row, "acct");
                String who = name != null ? name : (acct != null ? acct : "unknown");

                double[] totals = byReason.computeIfAbsent(key, k -> new double[3]);
                if (delta > 0) {
                    totals[0] += delta;
                    totalIn += delta;
                } else if (delta < 0) {
                    totals[1] += -delta;
                    totalOut += -delta;
                }
                totals[2]++;

                if ("wiic:pay".equals(reason) && delta > 0) {
                    payCount++;
                    payVolume += delta;
                } else if ("wiic:pay_fee".equals(reason) && delta < 0) {
                    payFees += -delta;
                }

                if (delta > 0 && !isTransfer(reason)) {
                    earnerTotal.merge(who, delta, Double::sum);
                    earnerSources.computeIfAbsent(who, k -> new HashMap<>()).merge(key, delta, Double::sum);
                }

                if ((actor != null && (actor.startsWith("staff:") || "console".equals(actor) || "rcon".equals(actor)))
                        || "iconomy:money_set".equals(reason) || "iconomy:money_reset".equals(reason)) {
                    staffActions.add(String.format("%s %+.0fc (%s%s)",
                            who, delta, actor != null ? actor : "unknown",
                            cmd != null ? " /" + cmd : ""));
                }
            }

            List<String> lines = new ArrayList<>();
            lines.add("WIIC Economy Report (" + from + " to " + today + " UTC, " + days + " day(s))");
            String ratio = totalOut > 0 ? String.format("%.2f", totalIn / totalOut) : "n/a";
            lines.add(String.format("Totals: in +%.0f c | out -%.0f c | net %+.0f c | in/out ratio %s",
                    totalIn, totalOut, totalIn - totalOut, ratio));

            Double wallets = ledger.totalWallets();
            long coinsOut = plugin.getMintBook() != null ? plugin.getMintBook().coinsOutValue() : 0L;
            lines.add(String.format("Current wallets: %s c | Coins out: %d c",
                    wallets != null ? String.format("%.0f", wallets) : "?", coinsOut));

            lines.add(String.format("/pay: %d transfer(s), %.0f c volume, %.0f c fees burned",
                    payCount, payVolume, payFees));

            lines.add("By reason/source:");
            List<Map.Entry<String, double[]>> sortedSources = new ArrayList<>(byReason.entrySet());
            sortedSources.sort((a, b) -> Double.compare(b.getValue()[0] + b.getValue()[1], a.getValue()[0] + a.getValue()[1]));
            for (int i = 0; i < Math.min(20, sortedSources.size()); i++) {
                Map.Entry<String, double[]> e = sortedSources.get(i);
                double[] v = e.getValue();
                lines.add(String.format("  %s: +%.0f / -%.0f (net %+.0f, %d tx)",
                        e.getKey(), v[0], v[1], v[0] - v[1], (long) v[2]));
            }

            if (!earnerTotal.isEmpty()) {
                lines.add("Top 10 earners (faucets):");
                List<Map.Entry<String, Double>> earners = new ArrayList<>(earnerTotal.entrySet());
                earners.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
                for (int i = 0; i < Math.min(10, earners.size()); i++) {
                    String player = earners.get(i).getKey();
                    double earned = earners.get(i).getValue();
                    String topSrc = earnerSources.getOrDefault(player, Map.of()).entrySet().stream()
                            .max(Map.Entry.comparingByValue())
                            .map(Map.Entry::getKey)
                            .orElse("?");
                    lines.add(String.format("  %d. %s: +%.0f c (top: %s)", i + 1, player, earned, topSrc));
                }
            }

            lines.add("Staff money actions: " + staffActions.size());
            for (int i = 0; i < Math.min(10, staffActions.size()); i++) {
                lines.add("  " + staffActions.get(i));
            }

            lines.add("Alerts: " + alertLines.size());
            for (int i = 0; i < Math.min(10, alertLines.size()); i++) {
                lines.add("  " + alertLines.get(i));
            }

            List<String> sameIp = readRecentSameIpPays(ledger.folder().resolve("same-ip-pay.log"), from);
            if (!sameIp.isEmpty()) {
                lines.add("Same-connection /pay pairs: " + sameIp.size());
                for (int i = 0; i < Math.min(10, sameIp.size()); i++) {
                    lines.add("  " + sameIp.get(i));
                }
            }

            if (saveAndPost) {
                saveReport(ledger.folder().resolve("reports").resolve("week-" + today + ".txt"), lines);
                if (plugin.getAlerts() != null) {
                    plugin.getAlerts().postReport("```\n" + String.join("\n", lines) + "\n```");
                }
            }
            return lines;
        });
    }

    private static boolean isTransfer(String reason) {
        if (reason == null) return false;
        return reason.equals("wiic:pay") || reason.equals("wiic:deposit")
                || reason.equals("wiic:pay_refund") || reason.equals("wiic:hold_release");
    }

    private List<String> readRecentSameIpPays(Path file, LocalDate from) {
        if (!Files.exists(file)) return List.of();
        List<String> out = new ArrayList<>();
        String fromPrefix = from.toString();
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line.length() >= 10 && line.substring(0, 10).compareTo(fromPrefix) >= 0) {
                    out.add(line);
                }
            }
        } catch (IOException ignored) {
        }
        return out;
    }

    private void saveReport(Path path, List<String> lines) {
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save weekly report: " + e.getMessage());
        }
    }
}
