package dev.ua.ikeepcalm.wiic.domain.money.service;

import dev.ua.ikeepcalm.wiic.utils.VaultUtil.Payment;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Remembers which payouts were made, one line per step in an append-only file. The wallet belongs to iConomyUnlocked,
 * so the payout and its receipt cannot be saved in one step: OPEN is on disk before the money moves and PAID after it.
 * A receipt that is still OPEN after a restart may or may not have been paid, so it is never paid again by itself.
 */
public class ReceiptBook {

    public enum State {OPEN, PAID, FAILED}

    public enum Outcome {PAID, FAILED, UNPROVEN}

    private final Path file;
    private final Map<String, State> states = new HashMap<>();

    public ReceiptBook(Path file) throws IOException {
        this.file = file;
        Files.createDirectories(file.getParent());
        if (!Files.exists(file)) return;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String[] parts = line.split("\t", 3);
            if (parts.length < 3) continue;
            for (State state : State.values()) {
                if (state.name().equals(parts[0])) states.put(parts[1] + "\t" + parts[2], state);
            }
        }
    }

    public synchronized Outcome pay(UUID player, String receipt, Supplier<Payment> deposit) {
        String key = key(player, receipt);
        State known = states.get(key);
        if (known == State.PAID) return Outcome.PAID;
        if (known == State.OPEN) return Outcome.UNPROVEN;
        try {
            write(State.OPEN, key);
        } catch (IOException e) {
            return Outcome.FAILED;
        }
        Payment payment = deposit.get();
        if (payment == Payment.INDETERMINATE) return Outcome.UNPROVEN;
        State result = payment.succeeded() ? State.PAID : State.FAILED;
        try {
            write(result, key);
        } catch (IOException e) {
            // The file still says OPEN, so after a restart this is held for staff instead of being paid again.
            states.put(key, result);
        }
        return result == State.PAID ? Outcome.PAID : Outcome.FAILED;
    }

    public synchronized State state(UUID player, String receipt) {
        return states.get(key(player, receipt));
    }

    private static String key(UUID player, String receipt) {
        return player + "\t" + receipt.replaceAll("\\s", "_");
    }

    private void write(State state, String key) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            // A crash can cut the last line short; the newline in front keeps the next one readable.
            channel.write(ByteBuffer.wrap(("\n" + state + "\t" + key + "\n").getBytes(StandardCharsets.UTF_8)));
            channel.force(true);
        }
        states.put(key, state);
    }
}
