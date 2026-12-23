package dev.ua.ikeepcalm.wiic.api;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Registered in Bukkit's ServicesManager. Pays money that must not arrive twice, also when the server crashes in between. */
public interface WalletReceipts {
    /**
     * Pays once per player and receipt.
     *
     * @return true when the money is in the wallet, now or from an earlier call with this receipt; false when nothing
     * was paid, or when a crash or an economy error left it unproven. Unproven payouts are logged and stay held for staff.
     */
    boolean pay(UUID player, long coppets, String receipt, String reason);

    /**
     * Same as {@link #pay}, off the calling thread: {@code pay} waits for the disk and the economy, so main-thread
     * callers use this one. The future completes on a WIIC thread.
     */
    CompletableFuture<Boolean> payAsync(UUID player, long coppets, String receipt, String reason);
}
