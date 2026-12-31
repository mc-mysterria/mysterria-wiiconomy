package dev.ua.ikeepcalm.wiic.api;

import org.bukkit.inventory.ItemStack;

import java.util.function.Supplier;

/** Registered in Bukkit's ServicesManager. Money itself moves through Vault; see {@link WalletReceipts} for payouts that must arrive once. */
public interface WiicApi {

    /** Runs a Vault call so that the money ledger notes why it happened. {@code ref} names the one payment and may be null. */
    <T> T tagged(String reason, String ref, Supplier<T> move);

    /** Fresh coins, unmarked: they belong to nobody until handed out. */
    ItemStack coins(Coin coin, int amount);

    enum Coin {VERL_DOR, LICK, COPPET}
}
