package dev.ua.ikeepcalm.wiic;

import dev.ua.ikeepcalm.wiic.api.WalletReceipts;
import dev.ua.ikeepcalm.wiic.api.WiicApi;
import dev.ua.ikeepcalm.wiic.commands.*;
import dev.ua.ikeepcalm.wiic.config.ShopConfig;
import dev.ua.ikeepcalm.wiic.config.WalletConfig;
import dev.ua.ikeepcalm.wiic.domain.money.service.AlertService;
import dev.ua.ikeepcalm.wiic.domain.money.service.BankQueue;
import dev.ua.ikeepcalm.wiic.domain.money.service.CoinCensus;
import dev.ua.ikeepcalm.wiic.domain.money.service.CoinDesk;
import dev.ua.ikeepcalm.wiic.domain.money.service.CoinSwitch;
import dev.ua.ikeepcalm.wiic.domain.money.service.MintBook;
import dev.ua.ikeepcalm.wiic.domain.money.service.MoneyLedger;
import dev.ua.ikeepcalm.wiic.domain.money.service.ReceiptBook;
import dev.ua.ikeepcalm.wiic.domain.money.service.ReceiptService;
import dev.ua.ikeepcalm.wiic.domain.money.service.ReconciliationService;
import dev.ua.ikeepcalm.wiic.domain.money.service.WeeklyReportService;
import dev.ua.ikeepcalm.wiic.domain.agora.market.model.MarketModule;
import dev.ua.ikeepcalm.wiic.domain.money.service.WiicApiService;
import dev.ua.ikeepcalm.wiic.domain.shop.model.ShopCatalog;
import dev.ua.ikeepcalm.wiic.domain.shop.model.ShopPricing;
import dev.ua.ikeepcalm.wiic.domain.shop.model.MarketIndex;
import dev.ua.ikeepcalm.wiic.domain.shop.service.PurchaseService;
import dev.ua.ikeepcalm.wiic.domain.shop.service.ShopServices;
import dev.ua.ikeepcalm.wiic.domain.wallet.models.WalletRecipe;
import dev.ua.ikeepcalm.wiic.listeners.TestIdentityMoneyListener;
import dev.ua.ikeepcalm.wiic.listeners.VillagerListener;
import dev.ua.ikeepcalm.wiic.listeners.WalletListener;
import dev.ua.ikeepcalm.wiic.utils.LatestWrite;
import dev.ua.ikeepcalm.wiic.utils.TransactionLogger;
import lombok.Getter;
import lombok.Setter;
import net.milkbowl.vault2.economy.Economy;
import org.bukkit.NamespacedKey;
import org.bukkit.event.Listener;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@Getter
@Setter
public class WIIC extends JavaPlugin {

    public static WIIC INSTANCE;

    private static String pluginNamespace;

    @Getter
    private static Economy econ = null;

    @Getter
    private WalletListener walletListener;

    @Getter
    private ShopServices shopServices;

    @Getter
    private MarketModule marketModule;

    @Getter
    private MoneyLedger ledger;

    @Getter
    private AlertService alerts;

    @Getter
    private CoinSwitch coinSwitch;

    @Getter
    private MintBook mintBook;

    @Getter
    private ReceiptService receipts;

    @Getter
    private CoinCensus coinCensus;

    @Getter
    private ReconciliationService reconciliation;

    @Getter
    private WeeklyReportService weeklyReport;

    @Getter
    private final CoinDesk coinDesk = new CoinDesk(this);

    /** Payments that must happen one after another, off the main thread: /pay, hold releases and receipt payouts. */
    @Getter
    private final ExecutorService moneyLane = Executors.newSingleThreadExecutor(task -> new Thread(task, "WIIC-Money"));

    public static String getNamespace() {
        return pluginNamespace;
    }

    @Override
    public void onLoad() {
        BankQueue.register(this);
    }

    @Override
    public void onEnable() {
        INSTANCE = this;
        pluginNamespace = new NamespacedKey(this, "dummy").getNamespace();

        getLogger().info("WIIC plugin enabled...");
        if (!new File(getDataFolder() + File.separator + "config.yml").exists()) {
            saveDefaultConfig();
        }
        WalletConfig.init();
        new WalletRecipe(this);
        walletListener = new WalletListener();
        registerEvents(walletListener, new VillagerListener(this));
        Objects.requireNonNull(getCommand("wallet")).setExecutor(new WalletCommand());
        Objects.requireNonNull(getCommand("shatter")).setExecutor(new ShatterCommand());
        WiicCommand wiicCommand = new WiicCommand(this);
        Objects.requireNonNull(getCommand("wiic")).setExecutor(wiicCommand);
        Objects.requireNonNull(getCommand("wiic")).setTabCompleter(wiicCommand);

        shopServices = buildShopServices();
        Objects.requireNonNull(getCommand("shop")).setExecutor(new ShopCommand(shopServices));
        shopServices.marketIndex().start();

        if (!setupEconomy()) {
            getLogger().severe(String.format("[%s] - Disabled due to no Vault dependency found!", getDescription().getName()));
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        alerts = new AlertService(this);
        coinSwitch = new CoinSwitch(this);
        mintBook = new MintBook(this);
        ledger = new MoneyLedger(this);
        if (ledger.start()) {
            ledger.setAlertSink(alerts::send);
        } else {
            ledger = null;
        }

        try {
            receipts = new ReceiptService(this, new ReceiptBook(getDataFolder().toPath().resolve("receipts.log")));
        } catch (IOException e) {
            getLogger().severe("Disabled because receipts.log cannot be read, payouts could be paid twice: " + e.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getServer().getServicesManager().register(WalletReceipts.class, receipts, this, ServicePriority.Normal);
        getServer().getServicesManager().register(WiicApi.class, new WiicApiService(), this, ServicePriority.Normal);

        coinCensus = new CoinCensus(this);
        coinCensus.start();

        PayCommand payCommand = new PayCommand(this);
        if (getCommand("pay") != null) {
            Objects.requireNonNull(getCommand("pay")).setExecutor(payCommand);
            Objects.requireNonNull(getCommand("pay")).setTabCompleter(payCommand);
        }
        LedgerCommand ledgerCommand = new LedgerCommand(this);
        if (getCommand("ledger") != null) {
            Objects.requireNonNull(getCommand("ledger")).setExecutor(ledgerCommand);
            Objects.requireNonNull(getCommand("ledger")).setTabCompleter(ledgerCommand);
        }

        // Underground Market — optional module; needs Vault, so wired after setupEconomy().
        marketModule = MarketModule.enableIfConfigured(this);
        if (marketModule != null) {
            MarketAdminCommand marketCommand = new MarketAdminCommand(marketModule);
            Objects.requireNonNull(getCommand("wiicmarket")).setExecutor(marketCommand);
            Objects.requireNonNull(getCommand("wiicmarket")).setTabCompleter(marketCommand);
        }

        registerEvents(new TestIdentityMoneyListener());

        reconciliation = new ReconciliationService(this);
        reconciliation.start();
        weeklyReport = new WeeklyReportService(this);
        weeklyReport.start();
    }

    private ShopServices buildShopServices() {
        ShopConfig shopConfig = new ShopConfig(this);
        ShopCatalog catalog = new ShopCatalog(shopConfig);
        MarketIndex marketIndex = new MarketIndex(this, shopConfig);
        ShopPricing pricing = new ShopPricing(catalog, marketIndex, shopConfig);
        PurchaseService purchaseService = new PurchaseService(this, shopConfig, catalog, pricing, marketIndex);
        return new ShopServices(shopConfig, catalog, pricing, marketIndex, purchaseService);
    }

    private boolean setupEconomy() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) {
            return false;
        }
        RegisteredServiceProvider<net.milkbowl.vault2.economy.Economy> rsp = getServer().getServicesManager().getRegistration(net.milkbowl.vault2.economy.Economy.class);
        if (rsp == null) {
            return false;
        }
        econ = rsp.getProvider();
        return econ != null;
    }

    @Override
    public void onDisable() {
        if (ledger != null) getServer().getOnlinePlayers().forEach(TestIdentityMoneyListener::revoke);
        if (weeklyReport != null) weeklyReport.stop();
        if (reconciliation != null) reconciliation.stop();
        if (coinCensus != null) coinCensus.stop();
        coinDesk.stop();
        moneyLane.shutdown();
        try {
            if (!moneyLane.awaitTermination(10, TimeUnit.SECONDS)) getLogger().severe("Some payments were still running at the stop");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (marketModule != null) marketModule.shutdown();
        if (ledger != null) ledger.stop();
        if (alerts != null) alerts.stop();
        if (shopServices != null) shopServices.marketIndex().stop();
        // Static, so it survives a plugin reload. A purchase whose callback was dropped
        // during shutdown would otherwise leave that player permanently unable to buy.
        PurchaseService.releaseAll();
        TransactionLogger.stop();
        LatestWrite.finishAll();
        getLogger().info("WIIC plugin disabled...");
    }

    private void registerEvents(Listener... listeners) {
        PluginManager pl = this.getServer().getPluginManager();
        for (Listener listener : listeners) {
            pl.registerEvents(listener, this);
        }
    }

}
