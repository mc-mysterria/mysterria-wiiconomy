package dev.ua.ikeepcalm.wiic.domain.money.service;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.domain.money.model.LedgerLine;
import dev.ua.ikeepcalm.wiic.utils.CoinUtil;
import dev.ua.ikeepcalm.wiic.utils.LatestWrite;
import org.bukkit.Location;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The mint book: for every coin mint mark, how many coins were minted, how many
 * were burned, and who minted them; plus the quarantine of held coins and the set
 * of players whose coins are on hold until staff clear them.
 *
 * <p>A mark is one per player, per UTC day, per coin type (for example
 * {@code L-261220-7f3a09c1}), so every coin a player withdraws in one day stacks.
 *
 * <p>Rules:
 * <ul>
 *   <li>{@link #mint} records the MINT line and saves the book <b>before</b> the
 *       caller hands the coins out. A crash in between leaves coins counted as
 *       minted but never handed over, which is the safe direction. It waits for the
 *       disk, so it must never run on the main thread.</li>
 *   <li>{@link #burn} accepts at most {@code minted - burned} coins of a mark. Any
 *       excess, any unknown mark and any unmarked coin is held in quarantine (a HOLD
 *       line plus an alert naming the mark, the minter and the depositor). It counts
 *       at once and is written soon after; {@link #awaitSaved} before paying for the
 *       burned coins, or a crash could leave them spendable next to the payment.</li>
 * </ul>
 *
 * <p>The book is one JSON file, replaced atomically, with a {@code .bak} copy of the
 * previous version. Every change is made in memory and written by {@link LatestWrite}.
 */
public class MintBook {

    private static final Gson GSON = new GsonBuilder().create();
    private static final DateTimeFormatter MARK_DAY = DateTimeFormatter.ofPattern("yyMMdd");

    public static final class Mark implements Cloneable {
        public String mark;
        public String type;
        public String owner;
        public String ownerName;
        public String day;
        public long minted;
        public long burned;
        public long held;

        public long out() {
            return Math.max(0, minted - burned);
        }

        @Override
        protected Mark clone() {
            try {
                return (Mark) super.clone();
            } catch (CloneNotSupportedException e) {
                throw new AssertionError(e);
            }
        }
    }

    public static final class Hold implements Cloneable {
        public String id;
        public String time;
        public String player;
        public String playerName;
        public String mark;
        public String type;
        public long count;
        public long value;
        public String why;
        public String source;
        public String status = "open";
        public String resolvedBy;
        public String resolvedAt;

        @Override
        protected Hold clone() {
            try {
                return (Hold) super.clone();
            } catch (CloneNotSupportedException e) {
                throw new AssertionError(e);
            }
        }
    }

    public record BurnResult(long burned, long held) {
    }

    private static final class Data {
        int version = 1;
        long holdSeq;
        Map<String, Mark> marks = new LinkedHashMap<>();
        List<Hold> holds = new ArrayList<>();
        Set<String> heldPlayers = new LinkedHashSet<>();

        Data copy() {
            Data copy = new Data();
            copy.version = version;
            copy.holdSeq = holdSeq;
            marks.forEach((key, mark) -> copy.marks.put(key, mark.clone()));
            holds.forEach(hold -> copy.holds.add(hold.clone()));
            copy.heldPlayers.addAll(heldPlayers);
            return copy;
        }
    }

    private final WIIC plugin;
    private final Path file;
    private final Path backup;
    private final LatestWrite writer = new LatestWrite();
    private Data data = new Data();

    public MintBook(WIIC plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("mint-book.json");
        this.backup = plugin.getDataFolder().toPath().resolve("mint-book.json.bak");
        load();
    }

    public boolean enabled() {
        return plugin.getConfig().getBoolean("ledger.mint-marks", true);
    }

    // -------------------------------------------------------------------------
    // Marks
    // -------------------------------------------------------------------------

    /** Deterministic mark for a player, coin type and UTC day. */
    public static String markFor(UUID player, String type, LocalDate day) {
        String code = CoinUtil.typeCode(type);
        String seed = (player == null ? "server" : player.toString()) + "|" + day + "|" + type;
        String hash;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(seed.getBytes(StandardCharsets.UTF_8));
            hash = String.format("%02x%02x%02x%02x", digest[0], digest[1], digest[2], digest[3]);
        } catch (NoSuchAlgorithmException e) {
            hash = Integer.toHexString(seed.hashCode());
        }
        return code + "-" + MARK_DAY.format(day) + "-" + hash;
    }

    public synchronized Mark mark(String mark) {
        return mark == null ? null : data.marks.get(mark);
    }

    public synchronized List<Mark> marks() {
        return new ArrayList<>(data.marks.values());
    }

    /** How many coins of this mark and type may still be paid in. */
    public synchronized long available(String mark, String type) {
        Mark record = mark == null ? null : data.marks.get(mark);
        return record != null && type.equals(record.type) ? record.out() : 0;
    }

    /** Total coins of a type in existence (minted minus burned), across all marks. */
    public synchronized long coinsOut(String type) {
        long out = 0;
        for (Mark mark : data.marks.values()) {
            if (type == null || type.equals(mark.type)) out += mark.out();
        }
        return out;
    }

    public synchronized long coinsOutAll() {
        long out = 0;
        for (Mark mark : data.marks.values()) out += mark.out();
        return out;
    }

    /** Total coppet value of all minted-minus-burned coins currently out in the world. */
    public synchronized long coinsOutValue() {
        long total = 0;
        for (Mark mark : data.marks.values()) {
            total += mark.out() * CoinUtil.coinValue(mark.type);
        }
        return total;
    }

    /** Any marks whose burned count exceeded minted (must always be empty). */
    public synchronized List<String> integrityViolations() {
        List<String> bad = new ArrayList<>();
        for (Mark mark : data.marks.values()) {
            if (mark.burned > mark.minted) {
                bad.add(mark.mark + " (burned " + mark.burned + " > minted " + mark.minted + ")");
            }
        }
        return bad;
    }

    // -------------------------------------------------------------------------
    // Mint / burn / hold
    // -------------------------------------------------------------------------

    /**
     * Records newly minted coins and returns the mark to stamp on them. The MINT
     * line is written and the book saved before this returns, so the caller can hand
     * the coins out safely. Never call it on the main thread. Returns null when mint
     * marks are switched off.
     */
    public String mint(UUID player, String name, String type, long count, LocalDate day, String reason, String ref) {
        if (!enabled() || count <= 0 || CoinUtil.coinValue(type) == 0) return null;
        LocalDate markDay = day == null ? LocalDate.now(ZoneOffset.UTC) : day;
        String mark = markFor(player, type, markDay);
        synchronized (this) {
            Mark record = data.marks.computeIfAbsent(mark, key -> {
                Mark fresh = new Mark();
                fresh.mark = key;
                fresh.type = type;
                fresh.day = markDay.toString();
                return fresh;
            });
            record.owner = player == null ? null : player.toString();
            record.ownerName = name;
            record.minted += count;
            save();
        }
        awaitSaved();

        MoneyLedger ledger = plugin.getLedger();
        if (ledger != null && ledger.isRunning()) {
            LedgerLine line = LedgerLine.of(LedgerLine.Kind.MINT)
                    .t(Instant.now())
                    .account(player)
                    .name(name)
                    .coin(type, count, mark)
                    .field("value", count * CoinUtil.coinValue(type))
                    .reason(reason)
                    .ref(ref);
            ledger.write(line);
        }
        return mark;
    }

    /**
     * Consumes up to {@code count} coins of a mark. The valid part is burned and
     * returned as {@link BurnResult#burned()}; the rest is held in quarantine and
     * returned as {@link BurnResult#held()}. When mint marks are off everything is
     * accepted and nothing is recorded.
     */
    public BurnResult burn(UUID player, String name, String type, String mark, long count, String reason, Location at) {
        if (!enabled()) return new BurnResult(count, 0);
        if (count <= 0) return new BurnResult(0, 0);
        Mark record;
        long valid;
        synchronized (this) {
            record = mark == null ? null : data.marks.get(mark);
            valid = Math.min(count, available(mark, type));
            if (valid > 0) {
                record.burned += valid;
                save();
            }
        }
        long excess = count - valid;
        if (valid > 0) writeBurn(player, name, type, valid, mark, reason, at);
        if (excess > 0) quarantine(player, name, type, mark, excess, reason, at);
        return new BurnResult(valid, excess);
    }

    /** Holds coins the caller has already taken from the player, without burning anything. */
    public void quarantine(UUID player, String name, String type, String mark, long count, String source, Location at) {
        Mark record = mark(mark);
        String why;
        if (mark == null) why = "unmarked";
        else if (record == null) why = "unknown mark";
        else if (!type.equals(record.type)) why = "wrong mark for this coin";
        else why = "more coins than were minted";
        hold(player, name, mark, type, count, why, source, at);
    }

    private void writeBurn(UUID player, String name, String type, long count, String mark, String reason, Location at) {
        MoneyLedger ledger = plugin.getLedger();
        if (ledger == null || !ledger.isRunning()) return;
        LedgerLine line = LedgerLine.of(LedgerLine.Kind.BURN)
                .t(Instant.now())
                .account(player)
                .name(name)
                .coin(type, count, mark)
                .field("value", count * CoinUtil.coinValue(type))
                .reason(reason);
        if (at != null) line.at(at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
        ledger.write(line);
    }

    private void hold(UUID player, String name, String mark, String type, long count, String why, String source, Location at) {
        Hold hold = new Hold();
        hold.time = Instant.now().toString();
        hold.player = player == null ? null : player.toString();
        hold.playerName = name;
        hold.mark = mark;
        hold.type = type;
        hold.count = count;
        hold.value = count * CoinUtil.coinValue(type);
        hold.why = why;
        hold.source = source;
        Mark record;
        synchronized (this) {
            hold.id = "h" + (++data.holdSeq);
            data.holds.add(hold);
            if (player != null && holdDays(data.holds, player) >= lockAfterDays()) data.heldPlayers.add(player.toString());
            record = mark == null ? null : data.marks.get(mark);
            if (record != null) record.held += count;
            save();
        }

        MoneyLedger ledger = plugin.getLedger();
        if (ledger != null && ledger.isRunning()) {
            LedgerLine line = LedgerLine.of(LedgerLine.Kind.HOLD)
                    .t(Instant.now())
                    .account(player)
                    .name(name)
                    .coin(type, count, mark)
                    .field("value", hold.value)
                    .field("hold", hold.id)
                    .reason("coin:" + why)
                    .msg(why);
            if (at != null) line.at(at.getWorld().getName(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
            ledger.write(line);
        }

        StringBuilder text = new StringBuilder();
        text.append("Held ").append(count).append(' ').append(type).append(" coin(s) worth ").append(hold.value)
                .append(" c from ").append(name == null ? "unknown" : name)
                .append(" (").append(why).append(')');
        if (mark != null) {
            text.append(", mark ").append(mark);
            if (record != null && record.ownerName != null) text.append(" minted by ").append(record.ownerName);
        }
        text.append(" [hold ").append(hold.id).append(']');

        AlertService alerts = plugin.getAlerts();
        if (alerts != null) alerts.send("COIN HOLD", text.toString());
        CoinSwitch coinSwitch = plugin.getCoinSwitch();
        if (coinSwitch != null) coinSwitch.recordHold(mark != null ? mark : "unmarked:" + hold.id, hold.value);
    }

    private int lockAfterDays() {
        return Math.max(1, plugin.getConfig().getInt("ledger.lock-after-days", 3));
    }

    /** On how many different days a player paid in copies that staff have not cleared. */
    public static long holdDays(List<Hold> holds, UUID player) {
        String id = player.toString();
        return holds.stream()
                .filter(hold -> id.equals(hold.player) && !"released".equals(hold.status))
                .map(hold -> hold.time.substring(0, 10))
                .distinct()
                .count();
    }

    /** What a player reads when some of their coins turn out to be copies. */
    public static String heldNotice(long count) {
        return count + " of these coins were copies, so they are worth nothing. Staff have them and can see who made them. "
                + "Your real coins are safe. Ask people to pay you with /pay instead.";
    }

    // -------------------------------------------------------------------------
    // Holds and player holds
    // -------------------------------------------------------------------------

    public synchronized List<Hold> holds(boolean openOnly) {
        List<Hold> out = new ArrayList<>();
        for (Hold hold : data.holds) {
            if (!openOnly || "open".equals(hold.status)) out.add(hold);
        }
        return out;
    }

    public synchronized Hold hold(String id) {
        for (Hold hold : data.holds) {
            if (hold.id.equalsIgnoreCase(id)) return hold;
        }
        return null;
    }

    public synchronized boolean markReleased(String id, String actor) {
        Hold hold = hold(id);
        if (hold == null || !"open".equals(hold.status)) return false;
        hold.status = "released";
        hold.resolvedBy = actor;
        hold.resolvedAt = Instant.now().toString();
        save();
        return true;
    }

    public synchronized boolean markKept(String id, String actor) {
        Hold hold = hold(id);
        if (hold == null || !"open".equals(hold.status)) return false;
        hold.status = "kept";
        hold.resolvedBy = actor;
        hold.resolvedAt = Instant.now().toString();
        save();
        return true;
    }

    /** True while a player's coins are on hold (no coin withdrawals, splits, tidy or /pay). */
    public synchronized boolean isPlayerHeld(UUID player) {
        return player != null && data.heldPlayers.contains(player.toString());
    }

    public synchronized boolean holdPlayer(UUID player) {
        if (player == null || !data.heldPlayers.add(player.toString())) return false;
        save();
        return true;
    }

    public synchronized boolean clearPlayerHold(UUID player) {
        if (player == null || !data.heldPlayers.remove(player.toString())) return false;
        save();
        return true;
    }

    public synchronized boolean hasOpenHoldFor(UUID player) {
        if (player == null) return false;
        String id = player.toString();
        for (Hold hold : data.holds) {
            if ("open".equals(hold.status) && id.equals(hold.player)) return true;
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // Persistence
    // -------------------------------------------------------------------------

    private void load() {
        if (!Files.exists(file) && !Files.exists(backup)) return;
        try {
            data = read(Files.exists(file) ? file : backup);
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().severe("Mint book could not be read (" + e.getMessage() + "); trying backup");
            try {
                if (Files.exists(backup)) {
                    data = read(backup);
                    plugin.getLogger().warning("Mint book restored from backup.");
                } else {
                    data = new Data();
                }
            } catch (IOException | RuntimeException alsoFailed) {
                plugin.getLogger().severe("Mint book backup unreadable: " + alsoFailed.getMessage());
                data = new Data();
            }
        }
        if (data.marks == null) data.marks = new LinkedHashMap<>();
        if (data.holds == null) data.holds = new ArrayList<>();
        if (data.heldPlayers == null) data.heldPlayers = new LinkedHashSet<>();
        // The whole book is written after every mint and burn, so marks with nothing left in the world are dropped.
        String oldest = LocalDate.now(ZoneOffset.UTC).minusDays(30).toString();
        data.marks.values().removeIf(mark -> mark.burned == mark.minted && mark.held == 0
                && mark.day != null && mark.day.compareTo(oldest) < 0);
    }

    private Data read(Path path) throws IOException {
        String json = Files.readString(path, StandardCharsets.UTF_8);
        Data parsed = GSON.fromJson(json, Data.class);
        return parsed == null ? new Data() : parsed;
    }

    private void save() {
        writer.submit(this::write);
    }

    /** Waits until every change so far is on disk. Never call it on the main thread. */
    public void awaitSaved() {
        writer.await();
    }

    private boolean write() {
        Data copy;
        synchronized (this) {
            copy = data.copy();
        }
        try {
            Files.createDirectories(file.getParent());
            if (Files.exists(file)) {
                Files.copy(file, backup, StandardCopyOption.REPLACE_EXISTING);
            }
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temp, GSON.toJson(copy), StandardCharsets.UTF_8);
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicUnsupported) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save the mint book: " + e.getMessage());
            return false;
        }
    }
}
