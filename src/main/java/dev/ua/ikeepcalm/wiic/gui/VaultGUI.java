package dev.ua.ikeepcalm.wiic.gui;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.domain.wallet.models.WalletData;
import dev.ua.ikeepcalm.wiic.config.WalletConfig;
import dev.ua.ikeepcalm.wiic.domain.wallet.services.PriceAppraiser;
import dev.ua.ikeepcalm.wiic.domain.wallet.services.SoldItemsManager;
import dev.ua.ikeepcalm.wiic.domain.money.service.CoinDesk;
import dev.ua.ikeepcalm.wiic.domain.money.service.CoinSwitch;
import dev.ua.ikeepcalm.wiic.domain.money.service.MintBook;
import dev.ua.ikeepcalm.wiic.domain.money.service.MoneyLedger;
import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.Menu;
import dev.ua.ikeepcalm.wiic.utils.*;
import dev.ua.ikeepcalm.wiic.utils.ChatUtil;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * The vault: a card per coin in the wallet to take it out, the bag's coins to put in and its ores to sell.
 * {@link VaultArt} draws it (docs/windows.md). Taking out, putting in and selling each ask first, in {@link ActionGUI}
 * and {@link SellingGUI}.
 */
public class VaultGUI {

    private static final String[] NAMES = {"Verl Dors", "Licks", "Coppets"};    // in the order of VaultArt.METALS
    private static final String GONE = "That stack is no longer in your bag.";
    private static final int STORAGE = 36;                                      // armour and off-hand slots follow

    private final PriceAppraiser priceAppraiser;
    private final SoldItemsManager soldItemsManager;

    public VaultGUI(PriceAppraiser priceAppraiser, SoldItemsManager soldItemsManager) {
        this.priceAppraiser = priceAppraiser;
        this.soldItemsManager = soldItemsManager;
    }

    public void openVault(Player player, Runnable onClose) {
        Inventory from = Menu.here(player);
        VaultUtil.getWalletData(player.getUniqueId()).thenAccept(data ->
                Bukkit.getScheduler().runTask(WIIC.INSTANCE, () ->
                        ifStillIn(from, player, () -> show(player, data, onClose), onClose)));
    }

    /** Runs {@code next} only if the player's window is still {@code from}: nobody who closed it is pulled back in. */
    private static void ifStillIn(Inventory from, Player player, Runnable next, Runnable onClose) {
        (Menu.left(player, from) ? onClose : next).run();
    }

    private void show(Player player, WalletData data, Runnable onClose) {
        PlayerInventory bag = player.getInventory();
        List<Integer> coins = new ArrayList<>();
        List<Integer> sellables = new ArrayList<>();
        ItemStack[] contents = bag.getContents();
        for (int i = 0; i < contents.length; i++) {
            if (contents[i] == null || contents[i].isEmpty()) continue;
            if (CoinUtil.isCoin(contents[i])) coins.add(i);
            else if (priceAppraiser.appraise(contents[i]) > 0) sellables.add(i);
        }

        VaultArt.Coins state = coinState(player);
        long[] wallet = {data.getVerlDors(), data.getLicks(), data.getCoppets()};
        VaultArt vault = new VaultArt(new VaultArt.State(theme(player), wallet, coins.size(), sellables.size(), state));
        Art art = vault.art;
        Menu menu = new Menu(player, art, VaultArt.TITLE);
        menu.onClose(() -> Bukkit.getScheduler().runTaskLater(WIIC.INSTANCE, onClose, 5L));

        for (int i = 0; i < wallet.length; i++) {
            String metal = VaultArt.METALS[i];
            int count = (int) wallet[i];
            if (count <= 0) {
                menu.locked(ChatUtil.WALLET, art.slots(metal), Menu.tip(CoinUtil.getCoin(metal, 1), NAMES[i], "None in your wallet"),
                        "You have no " + NAMES[i] + " in your wallet.");
                continue;
            }
            menu.button(art.slots(metal), Menu.tip(CoinUtil.getCoin(metal, Math.min(count, 64)), NAMES[i], "In your wallet: " + Menu.value(count),
                    state == VaultArt.Coins.ON ? "Click to take them out" : "You cannot take them out now"), () -> takeOut(menu, player, metal, count, onClose));
        }

        if (!coins.isEmpty()) {
            menu.reading(art.slots("put_in"), Menu.tip(Material.HOPPER, "Coins in your bag",
                    state == VaultArt.Coins.OFF ? "You cannot put them in now" : "Click a stack to put it in your wallet"));
            more(menu, art, "put_in_more", coins.size() - vault.coinSlots.length);
        }
        if (!sellables.isEmpty()) {
            menu.reading(art.slots("sell"), Menu.tip(Material.EMERALD, "Sell from your bag", "Click a stack to have it appraised"));
            more(menu, art, "sell_more", sellables.size() - vault.sellSlots.length);
        }
        for (int i = 0; i < vault.coinSlots.length; i++) {
            int slot = coins.get(i);
            ItemStack stack = contents[slot].clone();
            menu.item(vault.coinSlots[i], stack, () -> putIn(menu, player, slot, stack, onClose));
        }
        for (int i = 0; i < vault.sellSlots.length; i++) {
            int slot = sellables.get(i);
            ItemStack stack = contents[slot].clone();
            menu.item(vault.sellSlots[i], stack, () -> appraise(menu, player, slot, stack, onClose));
        }
        if (art.shows("empty")) {
            menu.reading(art.slots("empty"), Menu.tip(Material.PAPER, "Nothing to put in or sell",
                    "Coins and ores from your bag show here"));
        }

        menu.button(art.slots("back"), Menu.tip(Material.ARROW, "Back", "To your wallet"), () -> {
            menu.finish();
            new WalletGUI(priceAppraiser, soldItemsManager).reopen(player, onClose);
        });
        menu.reading(art.slots("total"), Menu.tip(Material.BUNDLE, "Your balance",
                Menu.value(VaultArt.spaced(vault.total)) + " coppets in your wallet"));
        if (art.shows("tidy")) {
            menu.button(art.slots("tidy"), Menu.tip(Material.GOLD_NUGGET, "Tidy coins",
                    "Combine coin stacks into fresh stacks under today's mark."), () -> {
                if (refusesCoins(player, true)) return;
                menu.finish();
                tidyCoins(player, onClose);
            });
        }
        menu.open();
    }

    private static void more(Menu menu, Art art, String key, int stacks) {
        if (art.shows(key)) menu.reading(art.slots(key), Menu.tip(Material.PAPER, "+" + stacks + " more", "Still in your bag"));
    }

    /** The leather of the player's wallet theme, told by the glyph its vault had in the config. */
    private static String theme(Player player) {
        String title = WalletConfig.getThemeString(player.getUniqueId(), "vault-title", "");
        return title.contains("golden") ? "golden" : title.contains("black") ? "black" : "bronze";
    }

    private static VaultArt.Coins coinState(Player player) {
        CoinSwitch coinSwitch = WIIC.INSTANCE.getCoinSwitch();
        if (coinSwitch != null && !coinSwitch.isEnabled()) return VaultArt.Coins.OFF;
        MintBook mintBook = WIIC.INSTANCE.getMintBook();
        return mintBook != null && mintBook.isPlayerHeld(player.getUniqueId()) ? VaultArt.Coins.HELD : VaultArt.Coins.ON;
    }

    private void takeOut(Menu menu, Player player, String metal, int count, Runnable onClose) {
        if (refusesCoins(player, true)) return;
        if (player.getInventory().firstEmpty() == -1) {
            Menu.refuse(player, ChatUtil.WALLET, "Your inventory is full!");
            return;
        }
        menu.finish();
        new ActionGUI(player, CoinUtil.getCoin(metal, count), new ActionGUI.ConfirmationCallback() {
            @Override
            public void onConfirm(ItemStack confirmed) {
                if (refusesCoins(player, true)) {
                    openVault(player, onClose);
                    return;
                }
                // Debit first, mint mark second, hand over third. The balance is the
                // real money and the coin is only a token for it, so the coin must
                // never exist before the coppets behind it are gone and recorded in
                // the mint book.
                ItemStack snapshot = confirmed.clone();
                CoinDesk desk = WIIC.INSTANCE.getCoinDesk();
                desk.run(player, () -> {
                    ItemStack minted = withdraw(player, snapshot);
                    return () -> {
                        if (minted != null) desk.handOver(player, List.of(minted));
                    };
                }, backHere(player, onClose));
            }

            @Override
            public void onCancel() {
                openVault(player, onClose);
            }
        }, onClose).open();
    }

    private void putIn(Menu menu, Player player, int slot, ItemStack stack, Runnable onClose) {
        if (refusesCoins(player, false) || changed(menu, player, slot, stack, onClose)) return;
        menu.finish();
        new ActionGUI(player, stack, new ActionGUI.ConfirmationCallback() {
            @Override
            public void onConfirm(ItemStack confirmed) {
                if (refusesCoins(player, false) || !takeFromBag(player, confirmed)) {
                    openVault(player, onClose);
                    return;
                }
                Location at = player.getLocation();
                WIIC.INSTANCE.getCoinDesk().run(player, () -> deposit(player, confirmed, at), backHere(player, onClose));
            }

            @Override
            public void onCancel() {
                openVault(player, onClose);
            }
        }, onClose).open();
    }

    private void appraise(Menu menu, Player player, int slot, ItemStack stack, Runnable onClose) {
        if (!player.getInventory().getItemInOffHand().isEmpty()) {
            Menu.refuse(player, ChatUtil.WALLET, "You must have an empty off-hand to perform this action!");
            return;
        }
        if (changed(menu, player, slot, stack, onClose)) return;
        menu.finish();
        new SellingGUI(player, stack, new SellingGUI.ConfirmationCallback() {
            @Override
            public void onConfirm(ItemStack confirmed) {
                if (!takeFromBag(player, confirmed)) {
                    openVault(player, onClose);
                    return;
                }
                Runnable back = backHere(player, onClose);
                Bukkit.getScheduler().runTaskAsynchronously(WIIC.INSTANCE, () -> {
                    sell(player, confirmed);
                    Bukkit.getScheduler().runTask(WIIC.INSTANCE, () -> {
                        // paid already: a crash must not hand the sold goods back
                        if (player.isConnected()) player.saveData();
                        back.run();
                    });
                });
            }

            @Override
            public void onCancel() {
                openVault(player, onClose);
            }
        }, priceAppraiser, soldItemsManager, onClose).open();
    }

    /** Back to the vault when the money has moved, if the player still waits in the window they clicked. */
    private Runnable backHere(Player player, Runnable onClose) {
        Inventory from = Menu.here(player);
        return () -> ifStillIn(from, player, () -> openVault(player, onClose), onClose);
    }

    /** The bag no longer holds what the vault shows in that slot, or it lies where it cannot be taken from. */
    private boolean changed(Menu menu, Player player, int slot, ItemStack shown, Runnable onClose) {
        if (!shown.equals(player.getInventory().getItem(slot))) {
            Menu.refuse(player, ChatUtil.WALLET, GONE);
            menu.finish();
            openVault(player, onClose);
            return true;
        }
        if (slot >= STORAGE) {
            Menu.refuse(player, ChatUtil.WALLET, "Move that stack into your bag first.");
            return true;
        }
        return false;
    }

    /** Takes exactly {@code stack} out of the bag, or nothing: what is not there is neither paid in nor sold. */
    private static boolean takeFromBag(Player player, ItemStack stack) {
        PlayerInventory bag = player.getInventory();
        // removeItem takes a part of the stack even when it reports leftovers, so ask first; it also changes its argument
        if (bag.containsAtLeast(stack, stack.getAmount()) && bag.removeItem(stack.clone()).isEmpty()) return true;
        Menu.refuse(player, ChatUtil.WALLET, GONE);
        return false;
    }

    // -------------------------------------------------------------------------
    // Economy operations
    // -------------------------------------------------------------------------

    /** Tells the player why coins cannot move now; {@code taking} also asks for a staff hold. */
    private static boolean refusesCoins(Player player, boolean taking) {
        CoinSwitch coinSwitch = WIIC.INSTANCE.getCoinSwitch();
        if (coinSwitch != null && !coinSwitch.isEnabled()) {
            Menu.refuse(player, ChatUtil.WALLET, "Coin transactions are temporarily disabled. Your wallet balance, /pay, and shops still work.");
            return true;
        }
        MintBook mintBook = WIIC.INSTANCE.getMintBook();
        if (taking && mintBook != null && mintBook.isPlayerHeld(player.getUniqueId())) {
            Menu.refuse(player, ChatUtil.WALLET, "Your coin withdrawals are currently on hold while staff review a coin hold.");
            return true;
        }
        return false;
    }

    private void tidyCoins(Player player, Runnable onClose) {
        List<ItemStack> removed = new ArrayList<>();
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack stack = contents[i];
            if (stack == null || stack.getType() == Material.AIR || !CoinUtil.isCoin(stack)) continue;
            removed.add(stack.clone());
            player.getInventory().setItem(i, null);
        }
        if (removed.isEmpty()) {
            openVault(player, onClose);
            return;
        }
        Location at = player.getLocation();
        WIIC.INSTANCE.getCoinDesk().run(player, () -> tidy(player, removed, at), backHere(player, onClose));
    }

    private Runnable tidy(Player player, List<ItemStack> removed, Location at) {
        MintBook mintBook = WIIC.INSTANCE.getMintBook();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        long validCoppets = 0;
        long heldCount = 0;
        for (ItemStack stack : removed) {
            String coinType = CoinUtil.coinType(stack);
            if (coinType == null) continue;
            long count = stack.getAmount();
            if (mintBook != null && mintBook.enabled()) {
                MintBook.BurnResult burn = mintBook.burn(
                        player.getUniqueId(), player.getName(), coinType,
                        CoinUtil.getMintMark(stack), count, "wiic:tidy", at);
                validCoppets += burn.burned() * CoinUtil.coinValue(coinType);
                heldCount += burn.held();
            } else {
                validCoppets += count * CoinUtil.coinValue(coinType);
            }
        }

        long verlDors = validCoppets / (64L * 64L);
        long rem = validCoppets % (64L * 64L);
        long licks = rem / 64L;
        long coppets = rem % 64L;

        List<ItemStack> fresh = new ArrayList<>(mintStacks(player, "verldor", verlDors, today, "wiic:tidy"));
        fresh.addAll(mintStacks(player, "lick", licks, today, "wiic:tidy"));
        fresh.addAll(mintStacks(player, "coppet", coppets, today, "wiic:tidy"));

        String message = heldCount > 0 ? "<#FF8080>" + MintBook.heldNotice(heldCount) : "<#80FF80>Your coins are tidied into fresh stacks.";
        return () -> {
            WIIC.INSTANCE.getCoinDesk().handOver(player, fresh);
            ChatUtil.send(player, ChatUtil.WALLET, message);
        };
    }

    private List<ItemStack> mintStacks(Player player, String coinType, long totalCount, LocalDate day, String reason) {
        List<ItemStack> stacks = new ArrayList<>();
        if (totalCount <= 0) return stacks;
        MintBook mintBook = WIIC.INSTANCE.getMintBook();
        String mark = mintBook != null
                ? mintBook.mint(player.getUniqueId(), player.getName(), coinType, totalCount, day, reason, null)
                : null;
        long left = totalCount;
        while (left > 0) {
            int batch = (int) Math.min(64L, left);
            ItemStack stack = CoinUtil.getCoin(coinType, batch);
            if (stack != null) {
                if (mark != null) CoinUtil.applyMintMark(stack, mark, day);
                stacks.add(stack);
            }
            left -= batch;
        }
        return stacks;
    }

    /** @return what is left to do on the main thread */
    private Runnable deposit(Player player, ItemStack item, Location at) {
        String coinType = CoinUtil.coinType(item);
        if (coinType == null) return () -> {};
        long unitValue = CoinUtil.coinValue(coinType);
        if (unitValue == 0) return () -> {};

        MintBook mintBook = WIIC.INSTANCE.getMintBook();
        long count = item.getAmount();
        long validCount = count;
        long heldCount = 0;
        if (mintBook != null && mintBook.enabled()) {
            MintBook.BurnResult burn = mintBook.burn(
                    player.getUniqueId(), player.getName(), coinType,
                    CoinUtil.getMintMark(item), count, "wiic:deposit", at);
            validCount = burn.burned();
            heldCount = burn.held();
        }

        String copies = heldCount > 0 ? "<#FF8080>" + MintBook.heldNotice(heldCount) : null;
        Runnable notice = () -> {
            if (copies != null) ChatUtil.send(player, ChatUtil.WALLET, copies);
        };
        if (validCount <= 0) return notice;
        // The burn must be on disk before the money moves, or a crash could leave the player with both.
        if (mintBook != null) mintBook.awaitSaved();

        long amount = validCount * unitValue;
        BigDecimal before = currentBalance(player);
        TransactionLogger.logBalance(player, before, "before deposit");
        MoneyLedger.tag("wiic:deposit", null, "self", null);
        boolean success = VaultUtil.deposit(player.getUniqueId(), amount);
        MoneyLedger.clearTag();
        TransactionLogger.logDeposit(player, item, amount, success);
        TransactionLogger.logBalance(player, currentBalance(player), "after deposit");
        if (success) return notice;

        WIIC.INSTANCE.getLogger().warning("Deposit of " + amount + " coppets failed for " + player.getName() + " (" + player.getUniqueId() + ")");
        List<ItemStack> returned = mintStacks(player, coinType, validCount, LocalDate.now(ZoneOffset.UTC), "wiic:deposit_refund");
        return () -> {
            notice.run();
            if (Bukkit.getPlayer(player.getUniqueId()) != null) {
                WIIC.INSTANCE.getCoinDesk().handOver(player, returned);
                ChatUtil.send(player, ChatUtil.WALLET, "<#FF8080>Deposit failed. Your verified coins have been returned.");
            } else {
                WIIC.INSTANCE.getLogger().severe("OWED: " + amount + " coppets to " + player.getName()
                        + " (" + player.getUniqueId() + ") after failed deposit while offline");
                WIIC.INSTANCE.getMoneyLane().execute(() -> WIIC.INSTANCE.getCoinDesk().burn(player, returned));
            }
        };
    }

    /** @return stamped coin stack if the coppets were taken, or null on failure. */
    private ItemStack withdraw(Player player, ItemStack item) {
        String coinType = CoinUtil.coinType(item);
        if (coinType == null) return null;
        long amount = CoinUtil.coinValue(coinType) * item.getAmount();
        if (amount == 0) return null;
        BigDecimal before = currentBalance(player);
        TransactionLogger.logBalance(player, before, "before withdraw");
        MoneyLedger.tag("wiic:withdraw", null, "self", null);
        boolean success = VaultUtil.withdraw(player.getUniqueId(), amount);
        MoneyLedger.clearTag();
        TransactionLogger.logWithdraw(player, item, amount, success);
        TransactionLogger.logBalance(player, currentBalance(player), "after withdraw");
        if (!success) {
            Bukkit.getScheduler().runTask(WIIC.INSTANCE, () ->
                    ChatUtil.send(player, ChatUtil.WALLET, "<#FF8080>Withdrawal failed. Please contact an administrator."));
            WIIC.INSTANCE.getLogger().warning("Withdraw of " + amount + " coppets failed for " + player.getName() + " (" + player.getUniqueId() + ")");
            return null;
        }
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        ItemStack out = item.clone();
        MintBook mintBook = WIIC.INSTANCE.getMintBook();
        if (mintBook != null && mintBook.enabled()) {
            String mark = mintBook.mint(player.getUniqueId(), player.getName(), coinType,
                    out.getAmount(), today, "wiic:withdraw", null);
            if (mark != null) CoinUtil.applyMintMark(out, mark, today);
        }
        return out;
    }

    private void sell(Player player, ItemStack item) {
        int value = priceAppraiser.appraise(item);
        if (!soldItemsManager.tryReserve(player, value)) {
            Bukkit.getScheduler().runTask(WIIC.INSTANCE, () -> {
                if (!ItemUtil.giveOrDrop(player, item)) {
                    WIIC.INSTANCE.getLogger().severe("OWED: " + item.getType() + " x" + item.getAmount()
                            + " to " + player.getName() + " (" + player.getUniqueId()
                            + ") — sale refused over the daily limit and they had already left");
                    return;
                }
                ChatUtil.send(player, ChatUtil.WALLET, "<#FF8080>That is over your daily selling limit, so your items have been returned.");
            });
            return;
        }
        BigDecimal before = currentBalance(player);
        TransactionLogger.logBalance(player, before, "before sell");
        MoneyLedger.tag("wiic:ore_sale", null, "self", null);
        boolean success = VaultUtil.deposit(player.getUniqueId(), value);
        MoneyLedger.clearTag();
        TransactionLogger.logSell(player, item, value, success);
        TransactionLogger.logBalance(player, currentBalance(player), "after sell");
        if (!success) {
            Bukkit.getScheduler().runTask(WIIC.INSTANCE, () -> {
                if (ItemUtil.giveOrDrop(player, item)) {
                    ChatUtil.send(player, ChatUtil.WALLET, "<#FF8080>The sale failed, so your items have been returned.");
                } else {
                    WIIC.INSTANCE.getLogger().severe("OWED: " + item.getType() + " x" + item.getAmount()
                            + " to " + player.getName() + " (" + player.getUniqueId()
                            + ") — sale failed and they had already left");
                }
            });
            WIIC.INSTANCE.getLogger().warning("Deposit of " + value + " coppets failed for " + player.getName() + " (" + player.getUniqueId() + ")");
            soldItemsManager.addSoldValue(player, -value);
        }
    }

    private static BigDecimal currentBalance(Player player) {
        if (WIIC.getEcon() == null) return BigDecimal.ZERO;
        BigDecimal balance = WIIC.getEcon().balance("iConomyUnlocked", player.getUniqueId());
        return balance != null ? balance : BigDecimal.ZERO;
    }
}
