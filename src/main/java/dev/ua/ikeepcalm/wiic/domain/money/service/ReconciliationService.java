package dev.ua.ikeepcalm.wiic.domain.money.service;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.domain.agora.integration.LandsHook;
import dev.ua.ikeepcalm.wiic.domain.agora.market.model.MarketModule;
import dev.ua.ikeepcalm.wiic.domain.money.model.LedgerLine;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Hourly economy reconciliation: verifies that the change in total wallets matches
 * the sum of recorded WALLET ledger deltas, checks ledger sequence continuity and
 * prior-day file integrity, checks mint-book invariants, and captures the full
 * supply breakdown (wallets, Lands banks, coins out, CoI owed,
 * unclaimed market proceeds, and Factions mailbox).
 */
public class ReconciliationService {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final double DRIFT_TOLERANCE = 0.5;

    public static final class Snapshot {
        public String at;
        public long lastSeq;
        public double walletsTotal;
        public double landsTotal;
        public double coinsOutTotal;
        public double coiOwedTotal;
        public double marketUnclaimedTotal;
        public double factionsMailboxTotal;
        public String checkedDay;
        public long checkedDayLines;
        public String checkedDaySha256;

        public double wholeSupply() {
            return walletsTotal + landsTotal + coinsOutTotal + coiOwedTotal
                    + marketUnclaimedTotal + factionsMailboxTotal;
        }
    }

    public record Result(
            boolean ok,
            boolean baselineCreated,
            Snapshot current,
            Snapshot previous,
            double walletDeltaExpected,
            double walletDeltaActual,
            double walletDrift,
            List<String> issues
    ) {
        public List<String> formatLines() {
            List<String> lines = new ArrayList<>();
            lines.add("Reconciliation (" + (ok ? "OK" : "FAILED") + "):");
            lines.add(String.format("  Wallets: %.0f c | Lands banks: %.0f c | Coins out: %.0f c",
                    current.walletsTotal, current.landsTotal, current.coinsOutTotal));
            lines.add(String.format("  CoI owed: %.0f c | Market unclaimed: %.0f c | Factions mailbox: %.0f c",
                    current.coiOwedTotal, current.marketUnclaimedTotal, current.factionsMailboxTotal));
            lines.add(String.format("  Whole supply: %.0f c (seq #%d)", current.wholeSupply(), current.lastSeq));
            if (baselineCreated) {
                lines.add("  First snapshot recorded as baseline.");
            } else {
                lines.add(String.format("  Wallet change: actual %+.0f c vs ledger %+.0f c (drift %+.2f c)",
                        walletDeltaActual, walletDeltaExpected, walletDrift));
            }
            if (!issues.isEmpty()) {
                for (String issue : issues) lines.add("  ISSUE: " + issue);
            }
            return lines;
        }
    }

    private final WIIC plugin;
    private final Path snapshotFile;
    private LandsHook landsHook;
    private BukkitTask nextTask;

    public ReconciliationService(WIIC plugin) {
        this.plugin = plugin;
        this.snapshotFile = plugin.getDataFolder().toPath().resolve("ledger").resolve(".reconcile.json");
        initLandsHook();
    }

    private void initLandsHook() {
        if (!plugin.getServer().getPluginManager().isPluginEnabled("Lands")) return;
        try {
            this.landsHook = new LandsHook(plugin);
        } catch (Throwable ignored) {
            this.landsHook = null;
        }
    }

    public void start() {
        stop();
        scheduleNextRun();
    }

    public void stop() {
        if (nextTask != null) {
            nextTask.cancel();
            nextTask = null;
        }
    }

    private void scheduleNextRun() {
        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        ZonedDateTime next = now.truncatedTo(ChronoUnit.HOURS).plusHours(1).plusMinutes(5);
        long delaySeconds = Math.max(60, Duration.between(now, next).getSeconds());
        nextTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            reconcile(true).whenComplete((res, err) -> {
                if (plugin.isEnabled()) {
                    Bukkit.getScheduler().runTask(plugin, this::scheduleNextRun);
                }
            });
        }, delaySeconds * 20L);
    }

    /**
     * Runs a reconciliation check. Main-thread-only inputs (Lands banks, plugin APIs) are
     * collected on the main thread first, then the market database, ledger scanning and snapshot I/O run async.
     */
    public CompletableFuture<Result> reconcile(boolean alertOnFailure) {
        CompletableFuture<Result> future = new CompletableFuture<>();
        Runnable collectMain = () -> {
            double landsTotal = readLandsTotal();
            List<String> silent = new ArrayList<>();
            double coiOwed = readPluginDouble("CircleOfImagination", "owedTotal", silent);
            CompletableFuture<?> factionsAsync = readFactionsMailbox();
            double factionsNow = factionsAsync == null
                    ? readPluginDouble("MysterriaFactions", "mailboxMoneyTotal", silent) : 0.0;
            long coinsOut = plugin.getMintBook() != null ? plugin.getMintBook().coinsOutValue() : 0L;
            List<String> mintViolations = plugin.getMintBook() != null
                    ? plugin.getMintBook().integrityViolations()
                    : List.of();

            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    double factionsMailbox = factionsNow;
                    if (factionsAsync != null) {
                        try {
                            factionsMailbox = ((Number) factionsAsync.get(2, TimeUnit.MINUTES)).doubleValue();
                        } catch (ExecutionException | TimeoutException | RuntimeException e) {
                            silent.add("MysterriaFactions");
                        }
                    }
                    if (!silent.isEmpty()) {
                        plugin.getLogger().warning("Balance check: " + String.join(", ", silent)
                                + " can't report the money it owes, so it counts as 0.");
                    }
                    double marketUnclaimed = readMarketUnclaimed();
                    Result result = finishReconcile(landsTotal, coinsOut, coiOwed,
                            marketUnclaimed, factionsMailbox, mintViolations, alertOnFailure);
                    future.complete(result);
                } catch (Throwable t) {
                    future.completeExceptionally(t);
                }
            });
        };

        if (Bukkit.isPrimaryThread()) {
            collectMain.run();
        } else {
            Bukkit.getScheduler().runTask(plugin, collectMain);
        }
        return future;
    }

    private Result finishReconcile(double landsTotal, long coinsOut, double coiOwed,
                                   double marketUnclaimed, double factionsMailbox,
                                   List<String> mintViolations, boolean alertOnFailure) {
        MoneyLedger ledger = plugin.getLedger();
        Snapshot prev = loadSnapshot();
        Snapshot cur = new Snapshot();
        cur.at = Instant.now().toString();
        MoneyLedger.WalletTotal read = ledger != null ? ledger.walletTotal() : new MoneyLedger.WalletTotal(0L, null);
        cur.lastSeq = read.lastSeq();
        Double wallets = read.wallets();
        cur.walletsTotal = wallets != null ? wallets : 0.0;
        cur.landsTotal = landsTotal;
        cur.coinsOutTotal = coinsOut;
        cur.coiOwedTotal = coiOwed;
        cur.marketUnclaimedTotal = marketUnclaimed;
        cur.factionsMailboxTotal = factionsMailbox;

        List<String> issues = new ArrayList<>();
        if (wallets == null) {
            issues.add("iConomy wallet totals unavailable");
        }
        for (String v : mintViolations) {
            issues.add("MintBook violation: " + v);
        }

        // Verify yesterday's file integrity if previously recorded, and record yesterday now.
        LocalDate yesterday = LocalDate.now(ZoneOffset.UTC).minusDays(1);
        if (ledger != null) {
            if (prev != null && prev.checkedDay != null && prev.checkedDaySha256 != null) {
                Path oldFile = ledger.folder().resolve(prev.checkedDay + ".jsonl");
                FileDigest actual = digestFile(oldFile);
                if (actual == null || !prev.checkedDaySha256.equals(actual.sha256)
                        || prev.checkedDayLines != actual.lines) {
                    issues.add("Ledger file tampered or truncated: " + prev.checkedDay + ".jsonl");
                }
            }
            Path yFile = ledger.folder().resolve(yesterday + ".jsonl");
            FileDigest yDigest = digestFile(yFile);
            if (yDigest != null) {
                cur.checkedDay = yesterday.toString();
                cur.checkedDayLines = yDigest.lines;
                cur.checkedDaySha256 = yDigest.sha256;
            }
        }

        boolean baselineCreated = (prev == null);
        double expectedDelta = 0.0;
        double actualDelta = 0.0;
        double drift = 0.0;

        if (prev != null && ledger != null) {
            LocalDate fromDay;
            try {
                fromDay = Instant.parse(prev.at).atZone(ZoneOffset.UTC).toLocalDate();
            } catch (RuntimeException e) {
                fromDay = LocalDate.now(ZoneOffset.UTC).minusDays(1);
            }
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            long expectedNextN = prev.lastSeq + 1;
            long gaps = 0;
            double coinsExpected = 0.0;
            double paidToLands = 0.0;
            double paidToMarket = 0.0;

            for (JsonObject row : ledger.readRange(fromDay, today)) {
                long n = MoneyLedger.longField(row, "n", -1);
                if (n <= prev.lastSeq || n > cur.lastSeq) continue;
                if (n != expectedNextN) {
                    gaps += Math.max(1, n - expectedNextN);
                }
                expectedNextN = n + 1;

                if ("WALLET".equals(MoneyLedger.stringField(row, "kind")) && MoneyLedger.hasField(row, "delta")) {
                    double delta = MoneyLedger.doubleField(row, "delta", 0.0);
                    expectedDelta += delta;
                    String reason = MoneyLedger.stringField(row, "reason");
                    String src = MoneyLedger.stringField(row, "src");
                    if (delta < 0 && src != null && src.startsWith("Lands")) paidToLands -= delta;
                    if (delta < 0 && reason != null && reason.startsWith("wiic:market_")) paidToMarket -= delta;
                } else if ("MINT".equals(MoneyLedger.stringField(row, "kind"))) {
                    coinsExpected += MoneyLedger.doubleField(row, "value", 0.0);
                } else if ("BURN".equals(MoneyLedger.stringField(row, "kind"))) {
                    coinsExpected -= MoneyLedger.doubleField(row, "value", 0.0);
                }
            }

            if (gaps > 0) {
                issues.add("Ledger sequence gap detected (" + gaps + " missing line number(s))");
            }
            actualDelta = cur.walletsTotal - prev.walletsTotal;
            drift = actualDelta - expectedDelta;
            if (Math.abs(drift) >= DRIFT_TOLERANCE) {
                issues.add(String.format("Wallet drift of %+.2f c (actual %+.2f c vs ledger %+.2f c)",
                        drift, actualDelta, expectedDelta));
            }
            // Money kept outside the wallets: coins must match their mint and burn lines, and land banks and unclaimed
            // market proceeds can't have grown by more than players paid in.
            double coinsDrift = cur.coinsOutTotal - prev.coinsOutTotal - coinsExpected;
            if (Math.abs(coinsDrift) >= DRIFT_TOLERANCE) {
                issues.add(String.format("Coins in the world are off by %+.0f c from their mint and burn lines", coinsDrift));
            }
            checkPaidIn(issues, "Land banks", cur.landsTotal - prev.landsTotal, paidToLands);
            checkPaidIn(issues, "Unclaimed market proceeds", cur.marketUnclaimedTotal - prev.marketUnclaimedTotal, paidToMarket);
        }

        boolean ok = issues.isEmpty();
        saveSnapshot(cur);

        if (ledger != null && ledger.isRunning()) {
            ledger.write(LedgerLine.of(LedgerLine.Kind.SUMMARY)
                    .t(Instant.now())
                    .field("ok", ok)
                    .field("wallets", cur.walletsTotal)
                    .field("lands", cur.landsTotal)
                    .field("coins_out", cur.coinsOutTotal)
                    .field("coi_owed", cur.coiOwedTotal)
                    .field("market_unclaimed", cur.marketUnclaimedTotal)
                    .field("factions_mailbox", cur.factionsMailboxTotal)
                    .field("supply", cur.wholeSupply())
                    .field("wallet_drift", drift)
                    .msg(ok ? "reconciliation ok" : String.join("; ", issues)));
        }

        if (!ok && alertOnFailure && plugin.getAlerts() != null) {
            plugin.getAlerts().send("RECONCILE", "Balance check failed: " + String.join(" | ", issues));
        }

        return new Result(ok, baselineCreated, cur, prev, expectedDelta, actualDelta, drift, issues);
    }

    private static void checkPaidIn(List<String> issues, String what, double grown, double paidIn) {
        if (grown - paidIn >= DRIFT_TOLERANCE) {
            issues.add(String.format("%s grew by %.0f c but players only paid in %.0f c", what, grown, paidIn));
        }
    }

    private double readLandsTotal() {
        if (landsHook == null) initLandsHook();
        if (landsHook == null) return 0.0;
        try {
            return landsHook.totalBanks();
        } catch (Throwable e) {
            plugin.getLogger().warning("Could not read Lands bank totals: " + e.getMessage());
            return 0.0;
        }
    }

    private double readMarketUnclaimed() {
        MarketModule market = plugin.getMarketModule();
        if (market == null || market.getServices() == null || market.getServices().ledger() == null) return 0.0;
        try {
            return market.getServices().ledger().totalUnclaimedSync();
        } catch (Throwable e) {
            plugin.getLogger().warning("Could not read market unclaimed proceeds: " + e.getMessage());
            return 0.0;
        }
    }

    /** The mailbox total Factions reads off the main thread, or null when it is missing or too old for that. */
    private CompletableFuture<?> readFactionsMailbox() {
        Plugin factions = plugin.getServer().getPluginManager().getPlugin("MysterriaFactions");
        if (factions == null || !factions.isEnabled()) return null;
        try {
            return (CompletableFuture<?>) factions.getClass().getMethod("mailboxMoneyTotalAsync").invoke(factions);
        } catch (NoSuchMethodException older) {
            return null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private double readPluginDouble(String pluginName, String methodName, List<String> silent) {
        try {
            Plugin target = plugin.getServer().getPluginManager().getPlugin(pluginName);
            if (target == null || !target.isEnabled()) return 0.0;
            Method m = target.getClass().getMethod(methodName);
            Object value = m.invoke(target);
            return value instanceof Number n ? n.doubleValue() : 0.0;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            silent.add(pluginName);
            return 0.0;
        }
    }

    private record FileDigest(long lines, String sha256) {
    }

    private FileDigest digestFile(Path path) {
        if (!Files.exists(path)) return null;
        try {
            byte[] bytes = Files.readAllBytes(path);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            String hash = HexFormat.of().formatHex(md.digest(bytes));
            long lines = 0;
            for (byte b : bytes) {
                if (b == '\n') lines++;
            }
            return new FileDigest(lines, hash);
        } catch (IOException | NoSuchAlgorithmException e) {
            return null;
        }
    }

    private Snapshot loadSnapshot() {
        if (!Files.exists(snapshotFile)) return null;
        try {
            return GSON.fromJson(Files.readString(snapshotFile, StandardCharsets.UTF_8), Snapshot.class);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private void saveSnapshot(Snapshot snapshot) {
        try {
            Files.createDirectories(snapshotFile.getParent());
            Files.writeString(snapshotFile, GSON.toJson(snapshot), StandardCharsets.UTF_8);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save reconciliation snapshot: " + e.getMessage());
        }
    }
}
