package dev.ua.ikeepcalm.wiic.api;

import java.util.UUID;

/** Registered in Bukkit's ServicesManager. Pays money that must not arrive twice, also when the server crashes in between. */
public interface WalletReceipts {
    /**
     * Pays once per player and receipt.
     *
     * @return true when the money is in the wallet, now or from an earlier call with this receipt; false when nothing
     * was paid, or when a crash or an economy error left it unproven. Unproven payouts are logged and stay held for staff.
     */
    boolean pay(UUID player, long coppets, String receipt, String reason);
}
