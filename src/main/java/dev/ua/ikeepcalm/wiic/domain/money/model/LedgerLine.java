package dev.ua.ikeepcalm.wiic.domain.money.model;

import com.google.gson.Gson;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * One append-only ledger line. Serialized as a single JSON object with omitted
 * nulls, so a line carries only the fields that apply to its {@link Kind}.
 *
 * <p>Field names follow the economy-changes spec: {@code n} (running number),
 * {@code t} (UTC ISO instant), {@code kind}, {@code acct}/{@code name},
 * {@code delta}/{@code before}/{@code after} (coppets), {@code src},
 * {@code reason}, {@code ref}, {@code actor}, {@code cmd}, {@code coin} and
 * {@code at}. Values are plain and immutable; a fraction anywhere is flagged by
 * the reconciler.
 */
public final class LedgerLine {

    public enum Kind {
        WALLET, MINT, BURN, HOLD, ADMIN, ALERT, SUMMARY
    }

    private static final Gson GSON = new Gson();

    private long n;
    private final Kind kind;
    private final Map<String, Object> fields = new LinkedHashMap<>();

    private LedgerLine(Kind kind) {
        this.kind = kind;
        fields.put("kind", kind.name());
    }

    public static LedgerLine of(Kind kind) {
        return new LedgerLine(kind);
    }

    public LedgerLine n(long value) {
        this.n = value;
        return this;
    }

    public LedgerLine t(Instant instant) {
        fields.put("t", instant.toString());
        return this;
    }

    public LedgerLine account(UUID uuid) {
        if (uuid != null) fields.put("acct", uuid.toString());
        return this;
    }

    public LedgerLine name(String name) {
        if (name != null && !name.isEmpty()) fields.put("name", name);
        return this;
    }

    /** Signed coppet change; whole numbers expected. */
    public LedgerLine delta(Double value) {
        if (value != null) fields.put("delta", value);
        return this;
    }

    public LedgerLine before(Double value) {
        if (value != null) fields.put("before", value);
        return this;
    }

    public LedgerLine after(Double value) {
        if (value != null) fields.put("after", value);
        return this;
    }

    public LedgerLine src(String source) {
        if (source != null && !source.isEmpty()) fields.put("src", source);
        return this;
    }

    public LedgerLine reason(String reason) {
        if (reason != null && !reason.isEmpty()) fields.put("reason", reason);
        return this;
    }

    public LedgerLine ref(String ref) {
        if (ref != null && !ref.isEmpty()) fields.put("ref", ref);
        return this;
    }

    /** Who caused it, e.g. {@code self}, {@code staff:<uuid> name}, {@code console}, {@code rcon}. */
    public LedgerLine actor(String actor) {
        if (actor != null && !actor.isEmpty()) fields.put("actor", actor);
        return this;
    }

    public LedgerLine cmd(String command) {
        if (command != null && !command.isEmpty()) fields.put("cmd", command);
        return this;
    }

    /** Coin identity for MINT/BURN/HOLD lines. */
    public LedgerLine coin(String type, long count, String mark) {
        Map<String, Object> coin = new LinkedHashMap<>();
        coin.put("type", type);
        coin.put("count", count);
        if (mark != null) coin.put("mark", mark);
        fields.put("coin", coin);
        return this;
    }

    /** Block position, e.g. for coin events and villager trades. */
    public LedgerLine at(String world, int x, int y, int z) {
        Map<String, Object> at = new LinkedHashMap<>();
        at.put("world", world);
        at.put("x", x);
        at.put("y", y);
        at.put("z", z);
        fields.put("at", at);
        return this;
    }

    public Kind kind() {
        return kind;
    }

    public long n() {
        return n;
    }

    /** Serializes as a single JSON object line, without a trailing newline. */
    public String toJson() {
        Map<String, Object> all = new LinkedHashMap<>();
        all.put("n", n);
        all.putAll(fields);
        return GSON.toJson(all);
    }
}
