package dev.ua.ikeepcalm.wiic.domain.money.service;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.domain.money.model.LedgerLine;
import dev.ua.ikeepcalm.wiic.utils.VaultUtil;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The append-only money ledger: every wallet change from every plugin, written as
 * one JSON line per event to {@code plugins/WIIC/ledger/<UTC date>.jsonl}, with a
 * running sequence number, balance before/after, source plugin and class, and a
 * reason/ref/actor/command when one was tagged.
 *
 * <p>This upgrades the old {@code MoneyFlowService}: it also listens to iConomy's
 * {@code AccountSetEvent}, {@code AccountResetEvent} and {@code AccountRemoveEvent}
 * so {@code /money set} and {@code /money reset} are recorded, and it carries the
 * extra context fields the reconciliation and alerting build on.
 *
 * <p>All event capture happens synchronously on the thread the economy call ran on
 * (so a thread-local reason tag and the current command are visible); only the file
 * append is queued onto a single writer thread, so lines land in order and a crash
 * can only lose the tail, never interleave or corrupt a line.
 */
public class LedgerService implements Listener {

    private static final String PKG = "io.github.townyadvanced.iconomy.events.";
    private static final String UPDATE_EVENT = PKG + "AccountUpdateEvent";
    private static final String SET_EVENT = PKG + "AccountSetEvent";
    private static final String RESET_EVENT = PKG + "AccountResetEvent";
    private static final String REMOVE_EVENT = PKG + "AccountRemoveEvent";
    private static final Set<String> TRANSPORT_PLUGINS = Set.of("iConomyUnlocked", "Vault", "VaultUnlocked");
    private static final String UNATTRIBUTED = "server";

    private final WIIC plugin;
    private final Path folder;
    private final Path seqFile;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> new Thread(r, "WIIC-Ledger"));
    private final AtomicLong nextSeq = new AtomicLong(1);
    private final Map<Class<?>, String> sourceByClass = new ConcurrentHashMap<>();
    private final StackWalker walker = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private final Map<UUID, Double> lastKnownBalance = new ConcurrentHashMap<>();

    // Command context, scoped to the command's execution on the main thread via a
    // thread-local cleared on the next tick, so an async plugin payment on another
    // thread never inherits it and a later main-thread payment after the command is
    // done never picks up a stale one.
    private final ThreadLocal<String[]> commandContext = new ThreadLocal<>();

    private final Set<UUID> resetPending = new HashSet<>();
    private final Map<UUID, Double> resetBefore = new java.util.HashMap<>();

    private MethodHandle updateUuid;
    private MethodHandle updateName;
    private MethodHandle updatePrevious;
    private MethodHandle updateBalance;
    private MethodHandle accountUuid;
    private MethodHandle accountName;
    private MethodHandle accountBalance;

    public LedgerService(WIIC plugin) {
        this.plugin = plugin;
        this.folder = plugin.getDataFolder().toPath().resolve("ledger");
        this.seqFile = folder.resolve(".seq");
    }

    /** Thread-local reason/ref tag for "the next money move on this thread". */
    private static final ThreadLocal<Tag> TAG = new ThreadLocal<>();

    public static final class Tag {
        final String reason;
        final String ref;
        final String actor;
        final String cmd;

        Tag(String reason, String ref, String actor, String cmd) {
            this.reason = reason;
            this.ref = ref;
            this.actor = actor;
            this.cmd = cmd;
        }
    }

    /** Tags the next wallet change on this thread with a reason and ref; clears any earlier tag. */
    public static void tag(String reason, String ref) {
        TAG.set(new Tag(reason, ref, null, null));
    }

    /** Tags the next wallet change with a reason, ref, actor and command. */
    public static void tag(String reason, String ref, String actor, String cmd) {
        TAG.set(new Tag(reason, ref, actor, cmd));
    }

    /** Removes any pending tag, whether it was consumed or not. */
    public static void clearTag() {
        TAG.remove();
    }

    public boolean start() {
        Plugin economy = plugin.getServer().getPluginManager().getPlugin("iConomyUnlocked");
        if (economy == null) return false;
        try {
            ClassLoader loader = economy.getClass().getClassLoader();
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();

            Class<? extends Event> updateClass = Class.forName(UPDATE_EVENT, true, loader).asSubclass(Event.class);
            updateUuid = lookup.findVirtual(updateClass, "getAccountUUID", MethodType.methodType(UUID.class));
            updateName = lookup.findVirtual(updateClass, "getAccountName", MethodType.methodType(String.class));
            updatePrevious = lookup.findVirtual(updateClass, "getPrevious", MethodType.methodType(double.class));
            updateBalance = lookup.findVirtual(updateClass, "getBalance", MethodType.methodType(double.class));

            Class<? extends Event> setClass = Class.forName(SET_EVENT, true, loader).asSubclass(Event.class);
            MethodHandle setAccount = lookup.findVirtual(setClass, "getAccount", MethodType.methodType(Object.class));
            MethodHandle setBalance = lookup.findVirtual(setClass, "getBalance", MethodType.methodType(double.class));

            Class<? extends Event> resetClass = Class.forName(RESET_EVENT, true, loader).asSubclass(Event.class);
            MethodHandle resetAccount = lookup.findVirtual(resetClass, "getAccount", MethodType.methodType(Object.class));

            Class<? extends Event> removeClass = Class.forName(REMOVE_EVENT, true, loader).asSubclass(Event.class);
            MethodHandle removeName = lookup.findVirtual(removeClass, "getAccountName", MethodType.methodType(String.class));

            // Holdings (returned by getAccount): getUUID / getName / balance.
            Class<?> holdingsClass = Class.forName("io.github.townyadvanced.iconomy.system.Holdings", true, loader);
            accountUuid = lookup.findVirtual(holdingsClass, "getUUID", MethodType.methodType(UUID.class));
            accountName = lookup.findVirtual(holdingsClass, "getName", MethodType.methodType(String.class));
            accountBalance = lookup.findVirtual(holdingsClass, "balance", MethodType.methodType(double.class));

            Files.createDirectories(folder);
            nextSeq.set(Math.max(readSeq(), maxNInToday()) + 1);

            register(updateClass, event -> {
                try {
                    double before = (double) updatePrevious.invoke(event);
                    double after = (double) updateBalance.invoke(event);
                    if (before == after) return;
                    UUID uuid = (UUID) updateUuid.invoke(event);
                    String name = (String) updateName.invoke(event);
                    recordWallet(uuid, name, before, after, after - before);
                } catch (Throwable e) {
                    plugin.getLogger().warning("Could not record ledger update: " + e);
                }
            });
            register(setClass, event -> {
                try {
                    Object holdings = setAccount.invoke(event);
                    double after = (double) setBalance.invoke(event);
                    UUID uuid = (UUID) accountUuid.invoke(holdings);
                    String name = (String) accountName.invoke(holdings);
                    onSet(uuid, name, after);
                } catch (Throwable e) {
                    plugin.getLogger().warning("Could not record ledger set: " + e);
                }
            });
            register(resetClass, event -> {
                try {
                    Object holdings = resetAccount.invoke(event);
                    UUID uuid = (UUID) accountUuid.invoke(holdings);
                    double before = (double) accountBalance.invoke(holdings);
                    resetPending.add(uuid);
                    resetBefore.put(uuid, before);
                } catch (Throwable e) {
                    plugin.getLogger().warning("Could not record ledger reset: " + e);
                }
            });
            register(removeClass, event -> {
                try {
                    String name = (String) removeName.invoke(event);
                    recordRemoval(name);
                } catch (Throwable e) {
                    plugin.getLogger().warning("Could not record ledger removal: " + e);
                }
            });

            plugin.getServer().getPluginManager().registerEvents(this, plugin);
            return true;
        } catch (ReflectiveOperationException | IOException | RuntimeException | LinkageError e) {
            plugin.getLogger().warning("Ledger disabled, iConomyUnlocked API not as expected: " + e);
            return false;
        }
    }

    private void register(Class<? extends Event> eventClass, java.util.function.Consumer<Event> handler) {
        plugin.getServer().getPluginManager().registerEvent(eventClass, this, EventPriority.MONITOR,
                (listener, event) -> handler.accept(event), plugin);
    }

    public void stop() {
        writer.shutdown();
        try {
            writer.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // -------------------------------------------------------------------------
    // Command context
    // -------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        String actor = "staff:" + event.getPlayer().getUniqueId() + " " + event.getPlayer().getName();
        armCommandContext(actor, event.getMessage().substring(1));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onServerCommand(ServerCommandEvent event) {
        CommandSender sender = event.getSender();
        String actor = sender instanceof Player player
                ? "staff:" + player.getUniqueId() + " " + player.getName()
                : "console";
        armCommandContext(actor, event.getCommand());
    }

    private void armCommandContext(String actor, String command) {
        commandContext.set(new String[]{actor, command});
        // Cleared on the next main-thread tick, after the command has run to completion.
        org.bukkit.Bukkit.getScheduler().runTask(plugin, commandContext::remove);
    }

    // -------------------------------------------------------------------------
    // Recording
    // -------------------------------------------------------------------------

    private void recordWallet(UUID uuid, String name, double before, double after, double delta) {
        Tag tag = TAG.get();
        if (tag != null) TAG.remove();
        if (uuid != null) lastKnownBalance.put(uuid, after);

        LedgerLine line = LedgerLine.of(LedgerLine.Kind.WALLET)
                .t(Instant.now())
                .account(uuid)
                .name(name)
                .delta(delta)
                .before(before)
                .after(after)
                .src(resolveSource());
        applyTag(line, tag);
        enqueue(line);
    }

    private void onSet(UUID uuid, String name, double after) {
        Double before;
        if (resetPending.remove(uuid)) {
            before = resetBefore.remove(uuid);
        } else {
            before = lastKnownBalance.get(uuid);
        }
        if (uuid != null) lastKnownBalance.put(uuid, after);
        Tag tag = TAG.get();
        if (tag != null) TAG.remove();

        LedgerLine line = LedgerLine.of(LedgerLine.Kind.WALLET)
                .t(Instant.now())
                .account(uuid)
                .name(name)
                .delta(before == null ? null : after - before)
                .before(before)
                .after(after)
                .src(resolveSource());
        applyTag(line, tag);
        enqueue(line);
    }

    private void recordRemoval(String name) {
        Tag tag = TAG.get();
        if (tag != null) TAG.remove();
        LedgerLine line = LedgerLine.of(LedgerLine.Kind.WALLET)
                .t(Instant.now())
                .name(name)
                .after(0.0)
                .src(resolveSource());
        applyTag(line, tag);
        enqueue(line);
    }

    /** Writes a non-wallet line (MINT/BURN/HOLD/ADMIN/ALERT/SUMMARY) directly. */
    public void write(LedgerLine line) {
        enqueue(line);
    }

    private void applyTag(LedgerLine line, Tag tag) {
        if (tag != null) {
            if (tag.reason != null) line.reason(tag.reason);
            if (tag.ref != null) line.ref(tag.ref);
            if (tag.actor != null) line.actor(tag.actor);
            if (tag.cmd != null) line.cmd(tag.cmd);
        } else {
            String[] ctx = commandContext.get();
            if (ctx != null) {
                line.cmd(ctx[1]);
                line.actor(ctx[0]);
            }
        }
    }

    private void enqueue(LedgerLine line) {
        writer.execute(() -> append(line));
    }

    private void append(LedgerLine line) {
        long n = nextSeq.getAndIncrement();
        line.n(n);
        String json = line.toJson();
        LocalDate day = LocalDate.now(ZoneOffset.UTC);
        try {
            writeSeq(n);
            Files.writeString(folder.resolve(day + ".jsonl"), json + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not write ledger line " + n + ": " + e.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // Sequence persistence
    // -------------------------------------------------------------------------

    private long readSeq() {
        try {
            if (Files.exists(seqFile)) return Long.parseLong(Files.readString(seqFile, StandardCharsets.UTF_8).trim());
        } catch (IOException | NumberFormatException ignored) {
        }
        return 0;
    }

    private void writeSeq(long n) throws IOException {
        Files.writeString(seqFile, Long.toString(n), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
    }

    /** Highest {@code n} in today's file, so a crash that lost the .seq write still skips ahead. */
    private long maxNInToday() {
        Path file = folder.resolve(LocalDate.now(ZoneOffset.UTC) + ".jsonl");
        if (!Files.exists(file)) return 0;
        long max = 0;
        try (var lines = Files.lines(file, StandardCharsets.UTF_8)) {
            for (String line : (Iterable<String>) lines::iterator) {
                int n = parseN(line);
                if (n > max) max = n;
            }
        } catch (IOException ignored) {
        }
        return max;
    }

    private int parseN(String line) {
        // "n" is always the first field: {"n":1234,...}
        if (line.length() < 6 || !line.startsWith("{")) return 0;
        int start = line.indexOf("\"n\":");
        if (start < 0) return 0;
        int numStart = start + 4;
        int end = numStart;
        while (end < line.length() && Character.isDigit(line.charAt(end))) end++;
        try {
            return Integer.parseInt(line.substring(numStart, end));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    // -------------------------------------------------------------------------
    // Source attribution
    // -------------------------------------------------------------------------

    private String resolveSource() {
        return walker.walk(frames -> frames
                .map(StackWalker.StackFrame::getDeclaringClass)
                .filter(type -> type != LedgerService.class && type != VaultUtil.class)
                .map(type -> sourceByClass.computeIfAbsent(type, this::sourceOf))
                .filter(source -> !source.isEmpty())
                .findFirst()
                .orElse(UNATTRIBUTED));
    }

    private String sourceOf(Class<?> type) {
        try {
            String owner = JavaPlugin.getProvidingPlugin(type).getName();
            if (TRANSPORT_PLUGINS.contains(owner)) return "";
            String name = type.getName();
            String simple = name.substring(name.lastIndexOf('.') + 1);
            int nested = simple.indexOf('$');
            return owner + "/" + (nested > 0 ? simple.substring(0, nested) : simple);
        } catch (IllegalArgumentException | IllegalStateException notPluginClass) {
            return "";
        }
    }

    // -------------------------------------------------------------------------
    // Summary (keeps /wiic money working)
    // -------------------------------------------------------------------------

    public CompletableFuture<List<String>> summarize(int days) {
        return CompletableFuture.supplyAsync(() -> {
            Map<String, double[]> bySource = new java.util.TreeMap<>();
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            for (int i = 0; i < days; i++) {
                Path file = folder.resolve(today.minusDays(i) + ".jsonl");
                if (!Files.exists(file)) continue;
                try (var lines = Files.lines(file, StandardCharsets.UTF_8)) {
                    lines.forEach(row -> tally(bySource, row));
                } catch (IOException e) {
                    plugin.getLogger().warning("Could not read " + file.getFileName() + ": " + e.getMessage());
                }
            }
            return format(bySource, days);
        }, writer);
    }

    private static void tally(Map<String, double[]> bySource, String row) {
        int idx = row.indexOf("\"delta\":");
        if (idx < 0) return;
        int start = idx + 8;
        int end = start;
        while (end < row.length() && (Character.isDigit(row.charAt(end)) || row.charAt(end) == '-' || row.charAt(end) == '.')) end++;
        if (end == start) return;
        double delta;
        try {
            delta = Double.parseDouble(row.substring(start, end));
        } catch (NumberFormatException malformed) {
            return;
        }
        String src = extractString(row, "\"src\":");
        if (src == null) src = "server";
        double[] totals = bySource.computeIfAbsent(src, key -> new double[3]);
        totals[delta > 0 ? 0 : 1] += Math.abs(delta);
        totals[2]++;
    }

    private static String extractString(String row, String key) {
        int idx = row.indexOf(key);
        if (idx < 0) return null;
        int start = row.indexOf('"', idx + key.length());
        if (start < 0) return null;
        int end = row.indexOf('"', start + 1);
        if (end < 0) return null;
        return row.substring(start + 1, end);
    }

    private static List<String> format(Map<String, double[]> bySource, int days) {
        List<String> out = new java.util.ArrayList<>();
        double in = 0;
        double outflow = 0;
        out.add("Money flow, last " + days + " day(s), in coppets:");
        List<Map.Entry<String, double[]>> sorted = new java.util.ArrayList<>(bySource.entrySet());
        sorted.sort((a, b) -> Double.compare(b.getValue()[0] + b.getValue()[1], a.getValue()[0] + a.getValue()[1]));
        for (Map.Entry<String, double[]> entry : sorted) {
            double[] totals = entry.getValue();
            in += totals[0];
            outflow += totals[1];
            out.add(String.format("%s: +%.0f / -%.0f (net %+.0f, %d tx)",
                    entry.getKey(), totals[0], totals[1], totals[0] - totals[1], (long) totals[2]));
        }
        out.add(String.format("Total: +%.0f / -%.0f (net %+.0f)", in, outflow, in - outflow));
        return out;
    }
}
