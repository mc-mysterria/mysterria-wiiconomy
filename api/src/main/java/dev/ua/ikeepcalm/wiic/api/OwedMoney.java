package dev.ua.ikeepcalm.wiic.api;

import java.util.concurrent.CompletableFuture;

/**
 * Money a plugin holds for players outside their wallets. A plugin registers it in Bukkit's ServicesManager, and WIIC's
 * hourly balance check counts it as part of the money supply.
 */
public interface OwedMoney {

    /** In coppets. Called on the main thread; the future may complete on another one. */
    CompletableFuture<Double> total();
}
