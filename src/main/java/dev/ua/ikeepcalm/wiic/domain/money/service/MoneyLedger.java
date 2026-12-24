package dev.ua.ikeepcalm.wiic.domain.money.service;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.domain.money.model.LedgerLine;
import dev.ua.ikeepcalm.wiic.utils.VaultUtil;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * The append-only money ledger: every wallet change from every plugin, written as
 * one JSON line per event to {@code plugins/WIIC/ledger/<UTC date>.jsonl}, with a
 * running sequence number, balance before/after, source plugin and class, and a
 * reason/ref/actor/command when one was tagged.
 *
 * <p>iConomyUnlocked fires {@code AccountUpdateEvent} for every add/subtract and then
 * fires {@code AccountSetEvent} from the {@code Holdings.set} it calls underneath, so
 * the set handler drops the set that is just the tail of an update. A direct set
 * ({@code /money set}) and a reset ({@code /money reset}, {@code AccountResetEvent}
 * followed by a set) are recorded with their own reason.
 *
 * <p>All event capture happens synchronously on the thread the economy call ran on
 * (so a thread-local reason tag and the current command are visible); only the file
 * append is queued onto a single writer thread, so lines land in order and a crash
 * can only lose the tail, never interleave or corrupt a line. The line is appended
 * before the sequence file is advanced, so a crash between the two leaves no gap.
 */
public class MoneyLedger implements Listener {

    private static final String PKG = "io.github.townyadvanced.iconomy.events.";
    private static final String UPDATE_EVENT = PKG + "AccountUpdateEvent";
    private static final String SET_EVENT = PKG + "AccountSetEvent";
    private static final String RESET_EVENT = PKG + "AccountResetEvent";
    private static final String REMOVE_EVENT = PKG + "AccountRemoveEvent";
    private static final String ICONOMY_CLASS = "io.github.townyadvanced.iconomy.iConomyUnlocked";
    private static final Set<String> TRANSPORT_PLUGINS = Set.of("iConomyUnlocked", "Vault", "VaultUnlocked");
    private static final String UNATTRIBUTED = "server";
    private static final String NARRATOR = "The Narrator";
    /** Two events closer than this with the same balance are one update (update event + its set tail). */
    private static final long UPDATE_TAIL_NANOS = TimeUnit.MILLISECONDS.toNanos(50);

    private final WIIC plugin;
    private final Path folder;
    private final Path seqFile;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "WIIC-Ledger");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicLong nextSeq = new AtomicLong(1);
    private final AtomicLong enqueued = new AtomicLong();
    private final Map<Class<?>, String> sourceByClass = new ConcurrentHashMap<>();
    private final StackWalker walker = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private final Map<UUID, Double> lastKnownBalance = new ConcurrentHashMap<>();
    private final Map<UUID, String> uuidToName = new ConcurrentHashMap<>();
    private final Map<String, UUID> nameToUuid = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastUpdateAt = new ConcurrentHashMap<>();
    private final Map<UUID, Double> lastUpdateBalance = new ConcurrentHashMap<>();
    private final Map<UUID, Double> resetBefore = new ConcurrentHashMap<>();
    private final Set<UUID> resetPending = ConcurrentHashMap.newKeySet();
    private final Set<String> seenRefs = ConcurrentHashMap.newKeySet();
    private final ThreadLocal<String[]> commandContext = new ThreadLocal<>();
    private final Map<String, Double> dailyPlayerFaucet = new ConcurrentHashMap<>();
    private final Set<String> dailyPlayerFaucetAlerted = ConcurrentHashMap.newKeySet();
    private final Map<String, Double> dailySourceInflow = new ConcurrentHashMap<>();
    private final Set<String> dailySourceSpikeAlerted = ConcurrentHashMap.newKeySet();
    private volatile LocalDate trackerDay = LocalDate.now(ZoneOffset.UTC);
    private final Map<String, Double> sourceAvg7d = new ConcurrentHashMap<>();

    private volatile boolean running;
    private volatile boolean balancesLoaded;
    private volatile BiConsumer<String, String> alertSink;

    private MethodHandle updateUuid;
    private MethodHandle updateName;
    private MethodHandle updatePrevious;
    private MethodHandle updateBalance;
    private MethodHandle setAccount;
    private MethodHandle setBalance;
    private MethodHandle resetAccount;
    private MethodHandle removeName;
    private MethodHandle accountUuid;
    private MethodHandle accountName;
    private MethodHandle accountBalance;
    private MethodHandle accountsGet;
    private MethodHandle accountsValues;
    private MethodHandle accountsMap;
    private MethodHandle accountHoldings;

    public MoneyLedger(WIIC plugin) {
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

    /** Where ledger alerts go (Discord and in-game). Set by WIIC once the alert service exists. */
    public void setAlertSink(BiConsumer<String, String> sink) {
        this.alertSink = sink;
    }

    public boolean isRunning() {
        return running;
    }

    public Path folder() {
        return folder;
    }

    public boolean start() {
        if (!plugin.getConfig().getBoolean("ledger.enabled", true)) return false;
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

            Class<?> holdingsClass = Class.forName("io.github.townyadvanced.iconomy.system.Holdings", true, loader);
            Class<? extends Event> setClass = Class.forName(SET_EVENT, true, loader).asSubclass(Event.class);
            setAccount = lookup.findVirtual(setClass, "getAccount", MethodType.methodType(holdingsClass));
            setBalance = lookup.findVirtual(setClass, "getBalance", MethodType.methodType(double.class));

            Class<? extends Event> resetClass = Class.forName(RESET_EVENT, true, loader).asSubclass(Event.class);
            resetAccount = lookup.findVirtual(resetClass, "getAccount", MethodType.methodType(holdingsClass));

            Class<? extends Event> removeClass = Class.forName(REMOVE_EVENT, true, loader).asSubclass(Event.class);
            removeName = lookup.findVirtual(removeClass, "getAccountName", MethodType.methodType(String.class));

            // Holdings (returned by getAccount): getUUID / getName / balance.
            accountUuid = lookup.findVirtual(holdingsClass, "getUUID", MethodType.methodType(UUID.class));
            accountName = lookup.findVirtual(holdingsClass, "getName", MethodType.methodType(String.class));
            accountBalance = lookup.findVirtual(holdingsClass, "balance", MethodType.methodType(double.class));

            // Accounts: the snapshot and wallet totals for reconciliation.
            try {
                Class<?> mainClass = Class.forName(ICONOMY_CLASS, true, loader);
                MethodHandle getAccounts = lookup.findStatic(mainClass, "getAccounts",
                        MethodType.methodType(Class.forName("io.github.townyadvanced.iconomy.system.Accounts", true, loader)));
                Class<?> accountsClass = Class.forName("io.github.townyadvanced.iconomy.system.Accounts", true, loader);
                Class<?> accountClass = Class.forName("io.github.townyadvanced.iconomy.system.Account", true, loader);
                accountsGet = MethodHandles.collectArguments(lookup.findVirtual(accountsClass, "get",
                        MethodType.methodType(accountClass, UUID.class, String.class)), 0, getAccounts);
                accountsValues = MethodHandles.filterReturnValue(getAccounts, lookup.findVirtual(accountsClass, "values",
                        MethodType.methodType(List.class)));
                accountsMap = MethodHandles.filterReturnValue(getAccounts, lookup.findVirtual(accountsClass, "getUUIDNameMap",
                        MethodType.methodType(Map.class)));
                accountHoldings = lookup.findVirtual(accountClass, "getHoldings", MethodType.methodType(holdingsClass));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError noAccountsApi) {
                plugin.getLogger().warning("Ledger account totals unavailable: " + noAccountsApi);
            }

            Files.createDirectories(folder);
            nextSeq.set(Math.max(readSeq(), maxNInLatestFile()) + 1);
            loadSeenRefs();
            refreshSourceBaselinesAsync();

            register(updateClass, event -> {
                try {
                    double before = (double) updatePrevious.invoke(event);
                    double after = (double) updateBalance.invoke(event);
                    if (before == after) return;
                    UUID uuid = (UUID) updateUuid.invoke(event);
                    String name = (String) updateName.invoke(event);
                    if (uuid != null) {
                        lastUpdateAt.put(uuid, System.nanoTime());
                        lastUpdateBalance.put(uuid, after);
                    }
                    recordWallet(uuid, name, before, after);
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
                    if (uuid != null) {
                        resetPending.add(uuid);
                        resetBefore.put(uuid, before);
                    }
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
            running = true;
            snapshotBalancesAsync();
            return true;
        } catch (ReflectiveOperationException | IOException | RuntimeException | LinkageError e) {
            plugin.getLogger().warning("Ledger disabled, iConomyUnlocked API not as expected: " + e);
            running = false;
            return false;
        }
    }

    private void register(Class<? extends Event> eventClass, java.util.function.Consumer<Event> handler) {
        plugin.getServer().getPluginManager().registerEvent(eventClass, this, EventPriority.MONITOR,
                (listener, event) -> handler.accept(event), plugin);
    }

    public void stop() {
        running = false;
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
    public void onJoin(PlayerJoinEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        String name = event.getPlayer().getName();
        if (!balancesLoaded || lastKnownBalance.containsKey(uuid)) return;
        try {
            Object holdings = accountHoldings.invoke(accountsGet.invoke(uuid, name));
            recordOpening(uuid, name, (double) accountBalance.invoke(holdings));
        } catch (Throwable e) {
            plugin.getLogger().warning("Could not record the opening balance of " + name + ": " + e);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        String message = event.getMessage();
        String command = message.startsWith("/") ? message.substring(1) : message;
        armCommandContext(playerActor(event.getPlayer(), command), command);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onServerCommand(ServerCommandEvent event) {
        CommandSender sender = event.getSender();
        String actor;
        if (sender instanceof Player player) {
            actor = playerActor(player, event.getCommand());
        } else if (sender.getClass().getSimpleName().contains("RemoteConsole")) {
            actor = "rcon";
        } else {
            actor = "console";
        }
        armCommandContext(actor, event.getCommand());
    }

    /**
     * Whether a wallet change came from a money command only staff can run. Players' own commands that cost or pay
     * money (a land deposit, a travel fare) are written to the ledger like any other change, without an alert.
     */
    private boolean isStaffMoneyCommand(String actor, String cmd) {
        if (cmd == null) return false;
        if ("console".equals(actor) || "rcon".equals(actor)) return true;
        return matchesCommand(cmd, plugin.getConfig().getStringList("ledger.alerts.staff-commands"));
    }

    private String playerActor(Player player, String command) {
        boolean staff = matchesCommand(command, plugin.getConfig().getStringList("ledger.alerts.staff-commands"));
        return (staff ? "staff:" : "player:") + player.getUniqueId() + " " + player.getName();
    }

    static boolean matchesCommand(String cmd, List<String> prefixes) {
        String line = cmd.strip().toLowerCase(Locale.ROOT);
        int space = line.indexOf(' ');
        int namespace = line.indexOf(':');
        if (namespace >= 0 && (space < 0 || namespace < space)) line = line.substring(namespace + 1);
        for (String prefix : prefixes) {
            String wanted = prefix.toLowerCase(Locale.ROOT);
            if (line.equals(wanted) || line.startsWith(wanted + " ")) return true;
        }
        return false;
    }

    private void armCommandContext(String actor, String command) {
        String trimmed = command.length() > 200 ? command.substring(0, 200) : command;
        commandContext.set(new String[]{actor, trimmed});
        // Cleared on the next main-thread tick, after the command has run to completion.
        try {
            Bukkit.getScheduler().runTask(plugin, commandContext::remove);
        } catch (RuntimeException disabling) {
            commandContext.remove();
        }
    }

    // -------------------------------------------------------------------------
    // Recording
    // -------------------------------------------------------------------------

    private void recordWallet(UUID uuid, String name, double before, double after) {
        Tag tag = TAG.get();
        if (tag != null) TAG.remove();
        recordOpening(uuid, name, before);
        remember(uuid, name, after);

        double delta = after - before;
        String source = resolveSource();
        LedgerLine line = LedgerLine.of(LedgerLine.Kind.WALLET)
                .t(Instant.now())
                .account(uuid)
                .name(name)
                .delta(delta)
                .before(before)
                .after(after)
                .src(source);
        applyTag(line, tag);
        enqueue(line);

        String actor = tag != null && tag.actor != null ? tag.actor : actorFromContext();
        String cmd = tag != null && tag.cmd != null ? tag.cmd : cmdFromContext();
        String src = source;
        String reason = tag != null ? tag.reason : null;
        checkRef(tag, uuid, reason);
        if (tag == null && isStaffMoneyCommand(actor, cmd)) {
            alert("STAFF", "Money changed by command: " + actor + " ran /" + cmd + " -> " + display(name, uuid)
                    + " " + signed(delta) + " c (balance " + money(after) + ")");
        } else if ("MysterriaDelivery".equals(src) || (src != null && src.startsWith("MysterriaDelivery/"))) {
            alert("SOURCE", "Webstore (MysterriaDelivery) moved money: " + display(name, uuid) + " " + signed(delta)
                    + " c" + (cmd != null ? " (/" + cmd + ")" : ""));
        } else if (UNATTRIBUTED.equals(src)) {
            alert("SOURCE", "Money moved with no plugin source: " + display(name, uuid) + " " + signed(delta)
                    + " c" + (cmd != null ? " (/" + cmd + " by " + actor + ")" : ""));
        }
        if (NARRATOR.equalsIgnoreCase(name) && delta < 0) {
            alert("NARRATOR", "The Narrator balance went down by " + money(-delta) + " c (now " + money(after) + ")");
        }
        if (delta > 0) {
            checkFaucetAndSpike(uuid, name, delta, reason, src);
        }
    }

    /** Writes the starting money of an account the ledger hasn't seen, because iConomy fires no event for a new account. */
    private void recordOpening(UUID uuid, String name, double balance) {
        if (!balancesLoaded || uuid == null || lastKnownBalance.putIfAbsent(uuid, balance) != null) return;
        remember(uuid, name, balance);
        if (balance == 0) return;
        enqueue(LedgerLine.of(LedgerLine.Kind.WALLET)
                .t(Instant.now())
                .account(uuid)
                .name(name)
                .delta(balance)
                .before(0.0)
                .after(balance)
                .reason("iconomy:account_open")
                .src("iConomyUnlocked"));
    }

    private void onSet(UUID uuid, String name, double after) {
        Long updateAt = uuid == null ? null : lastUpdateAt.get(uuid);
        Double updateAfter = uuid == null ? null : lastUpdateBalance.get(uuid);
        if (updateAt != null && updateAfter != null && updateAfter == after
                && System.nanoTime() - updateAt < UPDATE_TAIL_NANOS) {
            // The Holdings.set underneath a normal add/subtract: already recorded by the update event.
            return;
        }
        boolean fromReset = uuid != null && resetPending.remove(uuid);
        Double resetValue = fromReset ? resetBefore.remove(uuid) : null;
        Double before = fromReset ? resetValue : (uuid == null ? null : lastKnownBalance.get(uuid));
        remember(uuid, name, after);

        Tag tag = TAG.get();
        if (tag != null) TAG.remove();

        LedgerLine line = LedgerLine.of(LedgerLine.Kind.WALLET)
                .t(Instant.now())
                .account(uuid)
                .name(name)
                .delta(before == null ? null : after - before)
                .before(before)
                .after(after)
                .reason(fromReset ? "iconomy:money_reset" : "iconomy:money_set")
                .src(resolveSource());
        applyTag(line, tag);
        enqueue(line);

        String actor = tag != null && tag.actor != null ? tag.actor : actorFromContext();
        String cmd = tag != null && tag.cmd != null ? tag.cmd : cmdFromContext();
        String what = fromReset ? "reset" : "set";
        alert("STAFF", "Money " + what + ": " + display(name, uuid) + " "
                + (before == null ? "-> " + money(after) : money(before) + " -> " + money(after)
                + " (" + signed(after - before) + ")")
                + " c by " + (actor == null ? "unknown" : actor) + (cmd != null ? " (/"+ cmd + ")" : ""));
    }

    private void recordRemoval(String name) {
        Tag tag = TAG.get();
        if (tag != null) TAG.remove();
        String key = name == null ? null : name.toLowerCase();
        UUID uuid = key == null ? null : nameToUuid.get(key);
        Double before = uuid == null ? null : lastKnownBalance.get(uuid);
        if (uuid != null) lastKnownBalance.remove(uuid);
        if (key != null) nameToUuid.remove(key);

        LedgerLine line = LedgerLine.of(LedgerLine.Kind.WALLET)
                .t(Instant.now())
                .account(uuid)
                .name(name)
                .delta(before == null ? null : -before)
                .before(before)
                .after(0.0)
                .reason("iconomy:account_remove")
                .src(resolveSource());
        applyTag(line, tag);
        enqueue(line);

        alert("STAFF", "Account removed: " + (name == null ? "?" : name)
                + (before == null ? " (balance unknown)" : " with " + money(before) + " c")
                + actorSuffix(tag));
    }

    private void remember(UUID uuid, String name, double balance) {
        if (uuid != null) {
            lastKnownBalance.put(uuid, balance);
            if (name != null && !name.isEmpty()) {
                uuidToName.put(uuid, name);
                nameToUuid.put(name.toLowerCase(), uuid);
            }
        }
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

    private String actorFromContext() {
        String[] ctx = commandContext.get();
        return ctx == null ? null : ctx[0];
    }

    private String cmdFromContext() {
        String[] ctx = commandContext.get();
        return ctx == null ? null : ctx[1];
    }

    private void checkRef(Tag tag, UUID uuid, String reason) {
        if (tag == null || tag.ref == null) return;
        String key = tag.ref + "|" + uuid + "|" + reason;
        if (!seenRefs.add(key)) {
            alert("REF", "Same ref paid twice: " + tag.ref + " for " + display(null, uuid)
                    + (reason != null ? " (" + reason + ")" : ""));
        }
    }

    private void checkFaucetAndSpike(UUID uuid, String name, double delta, String reason, String src) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        if (!today.equals(trackerDay)) {
            trackerDay = today;
            dailyPlayerFaucet.clear();
            dailyPlayerFaucetAlerted.clear();
            dailySourceInflow.clear();
            dailySourceSpikeAlerted.clear();
            refreshSourceBaselinesAsync();
        }
        if (isTransferOrNonFaucet(reason)) return;

        if (uuid != null) {
            String key = uuid.toString();
            double total = dailyPlayerFaucet.merge(key, delta, Double::sum);
            double limit = playerFaucetLimit(uuid);
            if (total > limit && dailyPlayerFaucetAlerted.add(key)) {
                alert("FAUCET", "Player daily faucet total exceeded: " + display(name, uuid)
                        + " earned " + money(total) + " c today (limit " + money(limit) + " c)");
            }
        }

        String sourceKey = reason != null ? reason : (src != null ? src : UNATTRIBUTED);
        double sourceTotal = dailySourceInflow.merge(sourceKey, delta, Double::sum);
        double minSpike = plugin.getConfig().getDouble("ledger.alerts.spike-min-coppets", 2000.0);
        double spikeMult = plugin.getConfig().getDouble("ledger.alerts.spike-multiplier", 3.0);
        Double avg = sourceAvg7d.get(sourceKey);
        if (avg != null && avg > 0 && sourceTotal > minSpike && sourceTotal > avg * spikeMult
                && dailySourceSpikeAlerted.add(sourceKey)) {
            alert("SPIKE", "Source " + sourceKey + " paid " + money(sourceTotal) + " c today (7d avg "
                    + money(avg) + " c, >" + spikeMult + "x)");
        }
    }

    private static boolean isTransferOrNonFaucet(String reason) {
        if (reason == null) return false;
        return reason.equals("wiic:pay")
                || reason.equals("wiic:pay_refund")
                || reason.equals("wiic:deposit")
                || reason.equals("wiic:hold_release")
                || reason.startsWith("wiic:market_")
                || reason.endsWith("_refund");
    }

    private double playerFaucetLimit(UUID uuid) {
        int seq = queryCoiSequence(uuid);
        if (seq >= 0 && seq <= 5) {
            return plugin.getConfig().getDouble("ledger.alerts.faucet-limit-seq5", 8192.0);
        }
        if (seq == 6 || seq == 7) {
            return plugin.getConfig().getDouble("ledger.alerts.faucet-limit-seq7", 4096.0);
        }
        return plugin.getConfig().getDouble("ledger.alerts.faucet-limit-low", 2048.0);
    }

    private int queryCoiSequence(UUID uuid) {
        try {
            Plugin coi = plugin.getServer().getPluginManager().getPlugin("CircleOfImagination");
            if (coi == null || !coi.isEnabled()) return -1;
            Object api = coi.getClass().getMethod("getApi").invoke(coi);
            if (api == null) return -1;
            Object beyonder = api.getClass().getMethod("getBeyonder", UUID.class).invoke(api, uuid);
            if (beyonder == null) return -1;
            Object seq = beyonder.getClass().getMethod("getSequence").invoke(beyonder);
            return seq instanceof Number num ? num.intValue() : -1;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return -1;
        }
    }

    private void refreshSourceBaselinesAsync() {
        Thread thread = new Thread(() -> {
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            Map<String, Double> totals = new ConcurrentHashMap<>();
            for (int i = 1; i <= 7; i++) {
                for (JsonObject row : readDay(today.minusDays(i))) {
                    if (!"WALLET".equals(stringField(row, "kind"))) continue;
                    double delta = doubleField(row, "delta", 0);
                    if (delta <= 0) continue;
                    String reason = stringField(row, "reason");
                    if (isTransferOrNonFaucet(reason)) continue;
                    String key = reason != null ? reason : stringField(row, "src");
                    if (key == null) key = UNATTRIBUTED;
                    totals.merge(key, delta, Double::sum);
                }
            }
            sourceAvg7d.clear();
            for (Map.Entry<String, Double> entry : totals.entrySet()) {
                sourceAvg7d.put(entry.getKey(), entry.getValue() / 7.0);
            }
        }, "WIIC-Ledger-Baseline");
        thread.setDaemon(true);
        thread.start();
    }

    public long lastSeq() {
        return Math.max(0, nextSeq.get() - 1);
    }

    /** The wallet total together with the last ledger line it includes; {@code wallets} is null when unreadable. */
    public record WalletTotal(long lastSeq, Double wallets) {
    }

    /** Reads the total between two wallet changes, so a payment in flight doesn't look like drift. Not on the main thread. */
    public WalletTotal walletTotal() {
        WalletTotal read = new WalletTotal(lastSeq(), null);
        for (int attempt = 0; attempt < 50; attempt++) {
            long before = enqueued.get();
            try {
                writer.submit(() -> { }).get(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return read;
            } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException | RuntimeException e) {
                return read;
            }
            read = new WalletTotal(lastSeq(), totalWallets());
            if (enqueued.get() == before) return read;
        }
        return read;
    }

    public String resolveName(UUID uuid) {
        return uuid == null ? null : uuidToName.get(uuid);
    }

    public UUID resolveUuid(String name) {
        if (name == null || name.isBlank()) return null;
        try {
            return UUID.fromString(name);
        } catch (IllegalArgumentException ignored) {
        }
        return nameToUuid.get(name.toLowerCase());
    }

    private void alert(String type, String message) {
        BiConsumer<String, String> sink = alertSink;
        if (sink != null) {
            try {
                sink.accept(type, message);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Ledger alert failed: " + e.getMessage());
            }
        }
    }

    private void enqueue(LedgerLine line) {
        if (!running || writer.isShutdown()) return;
        enqueued.incrementAndGet();
        try {
            writer.execute(() -> append(line));
        } catch (RuntimeException rejected) {
            plugin.getLogger().warning("Ledger writer stopped; line dropped: " + line.kind());
        }
    }

    private void append(LedgerLine line) {
        long n = nextSeq.getAndIncrement();
        line.n(n);
        String json = line.toJson();
        LocalDate day = LocalDate.now(ZoneOffset.UTC);
        try {
            Files.createDirectories(folder);
            Files.writeString(folder.resolve(day + ".jsonl"), json + "\n",
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            // Advance the sequence file only after the line is in the day file.
            writeSeq(n);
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

    /** Highest {@code n} in the newest ledger file, so a crash that lost the .seq write still skips ahead. */
    private long maxNInLatestFile() {
        if (!Files.isDirectory(folder)) return 0;
        try (Stream<Path> files = Files.list(folder)) {
            Path newest = files
                    .filter(path -> path.getFileName().toString().endsWith(".jsonl"))
                    .max((a, b) -> a.getFileName().toString().compareTo(b.getFileName().toString()))
                    .orElse(null);
            if (newest == null) return 0;
            long max = 0;
            for (JsonObject row : readFile(newest)) {
                long n = longField(row, "n", 0);
                if (n > max) max = n;
            }
            return max;
        } catch (IOException | RuntimeException ignored) {
            return 0;
        }
    }

    private void loadSeenRefs() {
        for (JsonObject row : readDay(LocalDate.now(ZoneOffset.UTC))) {
            String ref = stringField(row, "ref");
            if (ref == null) continue;
            String acct = stringField(row, "acct");
            String reason = stringField(row, "reason");
            seenRefs.add(ref + "|" + acct + "|" + reason);
        }
    }

    // -------------------------------------------------------------------------
    // Reading the ledger back
    // -------------------------------------------------------------------------

    /** Parses one day file (UTC). Missing file gives an empty list. */
    public List<JsonObject> readDay(LocalDate day) {
        return readFile(folder.resolve(day + ".jsonl"));
    }

    /** Parses the day files from {@code from} to {@code toInclusive}, oldest first. */
    public List<JsonObject> readRange(LocalDate from, LocalDate toInclusive) {
        List<JsonObject> out = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(toInclusive); day = day.plusDays(1)) {
            out.addAll(readDay(day));
        }
        return out;
    }

    private List<JsonObject> readFile(Path file) {
        List<JsonObject> out = new ArrayList<>();
        if (!Files.exists(file)) return out;
        try (Stream<String> lines = Files.lines(file, StandardCharsets.UTF_8)) {
            lines.forEach(row -> {
                if (row == null || row.isBlank()) return;
                try {
                    JsonElement element = JsonParser.parseString(row);
                    if (element != null && element.isJsonObject()) out.add(element.getAsJsonObject());
                } catch (RuntimeException malformed) {
                    // A torn last line from a crash is kept out of the parsed view; the gap check sees it.
                }
            });
        } catch (IOException e) {
            plugin.getLogger().warning("Could not read " + file.getFileName() + ": " + e.getMessage());
        }
        return out;
    }

    public static String stringField(JsonObject row, String key) {
        JsonElement value = row.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
    }

    public static double doubleField(JsonObject row, String key, double fallback) {
        JsonElement value = row.get(key);
        if (value == null || !value.isJsonPrimitive()) return fallback;
        try {
            return value.getAsDouble();
        } catch (RuntimeException notANumber) {
            return fallback;
        }
    }

    public static long longField(JsonObject row, String key, long fallback) {
        JsonElement value = row.get(key);
        if (value == null || !value.isJsonPrimitive()) return fallback;
        try {
            return value.getAsLong();
        } catch (RuntimeException notANumber) {
            return fallback;
        }
    }

    public static boolean hasField(JsonObject row, String key) {
        return row.has(key) && !row.get(key).isJsonNull();
    }

    // -------------------------------------------------------------------------
    // Balances (through the iConomy account list, not Vault)
    // -------------------------------------------------------------------------

    /** Sum of every wallet balance, or null when the account list is not available. */
    @SuppressWarnings("unchecked")
    public Double totalWallets() {
        if (accountsValues == null) return null;
        try {
            List<Double> values = (List<Double>) accountsValues.invoke();
            double total = 0;
            for (Double value : values) {
                if (value != null) total += value;
            }
            return total;
        } catch (Throwable e) {
            plugin.getLogger().warning("Could not read wallet total: " + e);
            return null;
        }
    }

    /** Seeds the before-balance cache once at startup so /money set after a restart still shows before. */
    private void snapshotBalancesAsync() {
        if (accountsGet == null || accountsMap == null || accountHoldings == null) return;
        Thread thread = new Thread(() -> {
            try {
                Map<UUID, String> accounts = (Map<UUID, String>) accountsMap.invoke();
                for (Map.Entry<UUID, String> entry : accounts.entrySet()) {
                    if (!running) return;
                    Object account = accountsGet.invoke(entry.getKey(), entry.getValue());
                    if (account == null) continue;
                    Object holdings = accountHoldings.invoke(account);
                    if (holdings == null) continue;
                    double balance = (double) accountBalance.invoke(holdings);
                    lastKnownBalance.putIfAbsent(entry.getKey(), balance);
                    if (entry.getValue() != null) {
                        uuidToName.putIfAbsent(entry.getKey(), entry.getValue());
                        nameToUuid.putIfAbsent(entry.getValue().toLowerCase(), entry.getKey());
                    }
                }
                balancesLoaded = true;
            } catch (Throwable e) {
                plugin.getLogger().fine("Balance snapshot stopped: " + e);
            }
        }, "WIIC-Ledger-Snapshot");
        thread.setDaemon(true);
        thread.start();
    }

    /** Last balance seen for an account this session (from events or the startup snapshot), or null. */
    public Double lastKnownBalance(UUID uuid) {
        return uuid == null ? null : lastKnownBalance.get(uuid);
    }

    // -------------------------------------------------------------------------
    // Source attribution
    // -------------------------------------------------------------------------

    private String resolveSource() {
        return walker.walk(frames -> frames
                .map(StackWalker.StackFrame::getDeclaringClass)
                .filter(type -> type != MoneyLedger.class && type != VaultUtil.class)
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
                for (JsonObject row : readDay(today.minusDays(i))) {
                    String kind = stringField(row, "kind");
                    if (!"WALLET".equals(kind) || !hasField(row, "delta")) continue;
                    double delta = doubleField(row, "delta", 0);
                    String src = stringField(row, "src");
                    if (src == null) src = UNATTRIBUTED;
                    double[] totals = bySource.computeIfAbsent(src, key -> new double[3]);
                    totals[delta > 0 ? 0 : 1] += Math.abs(delta);
                    totals[2]++;
                }
            }
            return format(bySource, days);
        });
    }

    private static List<String> format(Map<String, double[]> bySource, int days) {
        List<String> out = new ArrayList<>();
        double in = 0;
        double outflow = 0;
        out.add("Money flow, last " + days + " day(s), in coppets:");
        List<Map.Entry<String, double[]>> sorted = new ArrayList<>(bySource.entrySet());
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

    // -------------------------------------------------------------------------
    // Formatting helpers
    // -------------------------------------------------------------------------

    private static String display(String name, UUID uuid) {
        if (name != null && !name.isEmpty()) return name + (uuid != null ? " (" + uuid + ")" : "");
        return uuid != null ? uuid.toString() : "unknown";
    }

    private static String money(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
    }

    private static String signed(double value) {
        return (value > 0 ? "+" : "") + money(value);
    }

    private static String actorSuffix(Tag tag) {
        return tag != null && tag.actor != null ? " by " + tag.actor : "";
    }
}
