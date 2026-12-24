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
import dev.ua.ikeepcalm.wiic.utils.*;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import xyz.xenondevs.invui.gui.Gui;
import xyz.xenondevs.invui.item.Item;
import xyz.xenondevs.invui.window.Window;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Vault GUI — shows the player's stored wallet balance and actionable inventory items.
 *
 * <p>Configured via {@code vault-gui} in {@code config.yml}:
 * <ul>
 *   <li>{@code title}                  — MiniMessage title (supports custom-texture chars)</li>
 *   <li>{@code background}             — Material name for the backdrop pane</li>
 *   <li>{@code items.*}                — Static items (e.g. {@code balance}) with standard
 *       item config keys; {@code name}/{@code lore} support {@code %balance%}</li>
 *   <li>{@code wallet-coins-start}     — {@code [x, y]} start slot for wallet coins (fills right)</li>
 *   <li>{@code inventory-items-start}  — {@code [x, y]} start slot for player items (7 a row, fills down)</li>
 * </ul>
 *
 * <p>Layout with defaults ({@code wallet-coins-start: [3,0]}, {@code inventory-items-start: [1,1]}):
 * <pre>
 *   Row 0:  # [balance] # [VerlDor] [Lick] [Coppet] # # #
 *   Row 1:  # [item₁] … [item₇] #
 *   Row 2:  # [item₈] … [item₁₄] #
 * </pre>
 */
public class VaultGUI {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final PriceAppraiser priceAppraiser;
    private final SoldItemsManager soldItemsManager;

    public VaultGUI(PriceAppraiser priceAppraiser, SoldItemsManager soldItemsManager) {
        this.priceAppraiser = priceAppraiser;
        this.soldItemsManager = soldItemsManager;
    }

    public void openVault(Player player, Runnable onClose) {
        Bukkit.getScheduler().runTaskAsynchronously(WIIC.INSTANCE, () -> openVaultSync(player, onClose));
    }

    private void openVaultSync(Player player, Runnable onClose) {
        ConfigurationSection config = WIIC.INSTANCE.getConfig().getConfigurationSection("vault-gui");
        if (config == null) {
            player.sendMessage(MM.deserialize("<red>Configuration for 'vault-gui' is missing in config.yml!"));
            return;
        }

        WalletData data = VaultUtil.getWalletData(player.getUniqueId()).join();

        // Normalise currency tiers before display
        while (data.getLicks() >= 64) {
            data.setLicks(data.getLicks() - 64);
            data.setVerlDors(data.getVerlDors() + 1);
        }
        while (data.getCoppets() >= 64) {
            data.setCoppets(data.getCoppets() - 64);
            data.setLicks(data.getLicks() + 1);
        }

        // Wallet coins — up to 3 denominations (VerlDor, Lick, Coppet)
        List<ItemStack> walletCoins = new ArrayList<>();
        if (data.getVerlDors() > 0) walletCoins.add(CoinUtil.getVerlDor(data.getVerlDors()));
        if (data.getLicks() > 0) walletCoins.add(CoinUtil.getLick(data.getLicks()));
        if (data.getCoppets() > 0) walletCoins.add(CoinUtil.getCoppet(data.getCoppets()));

        // Player inventory — coins first (deposit), then sellable items (sell)
        List<ItemStack> coins = new ArrayList<>();
        List<ItemStack> sellables = new ArrayList<>();
        for (ItemStack stack : player.getInventory().getContents()) {
            if (stack == null || stack.getType() == Material.AIR) continue;
            if (CoinUtil.isCoin(stack)) coins.add(stack);
            else if (priceAppraiser.appraise(stack) > 0) sellables.add(stack);
        }
        List<ItemStack> inventoryItems = new ArrayList<>(coins);
        inventoryItems.addAll(sellables);

        // Flag prevents onClose running when navigating to ActionGUI / SellingGUI
        boolean[] actionClose = {false};

        // Build 3-row GUI — all slots start as the configured background pane
        Material bg = WalletConfig.getThemeBackground(player.getUniqueId(), GuiUtil.backgroundMaterial(config));
        Gui gui = Gui.builder()
                .setStructure(
                        "# # # # # # # # #",
                        "# # # # # # # # #",
                        "# # # # # # # # #")
                .addIngredient('#', GuiUtil.emptyPane(bg))
                .build();

        // -- Static config-driven items (e.g. balance header) --
        ConfigurationSection items = config.getConfigurationSection("items");
        if (items != null) {
            for (String key : items.getKeys(false)) {
                ConfigurationSection section = items.getConfigurationSection(key);
                if (section == null) continue;
                int slot = GuiUtil.itemSlot(section);
                if (slot < 0 || slot >= 27) continue;
                ItemStack item = GuiUtil.createConfigItem(section, player);
                gui.setItem(slot, Item.builder().setItemProvider(item).build());
            }
        }

        // -- Wallet coins (withdrawal) --
        int coinStart = GuiUtil.slotIndex(config, "wallet-coins-start");
        if (coinStart < 0) coinStart = 3; // default: col 3, row 0
        for (int i = 0; i < walletCoins.size() && i < 5; i++) {
            final ItemStack coin = walletCoins.get(i);
            final int slotIdx = coinStart + i;
            if (slotIdx >= 27) break;
            gui.setItem(slotIdx, Item.builder()
                    .setItemProvider(coin)
                    .addClickHandler(click -> {
                        ClickType clickType = click.clickType();
                        if (!clickType.isLeftClick() && !clickType.isRightClick()) return;
                        if (actionClose[0]) return;
                        if (!checkCoinsAllowed(player, true)) return;
                        if (player.getInventory().firstEmpty() == -1) {
                            player.sendMessage(MM.deserialize("<red>Your inventory is full!"));
                            return;
                        }
                        actionClose[0] = true;
                        new ActionGUI(player, coin, new ActionGUI.ConfirmationCallback() {
                            @Override
                            public void onConfirm(ItemStack confirmed) {
                                if (!checkCoinsAllowed(player, true)) {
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
                                }, () -> openVault(player, onClose));
                            }

                            @Override
                            public void onCancel() {
                                openVault(player, onClose);
                            }
                        }, onClose).open();
                    })
                    .build());
        }

        // -- Tidy coins button (merges mixed-day stacks into today's mint mark) --
        int tidySlot = config.getInt("tidy-slot", 8);
        if (!coins.isEmpty() && tidySlot >= 0 && tidySlot < 27) {
            ItemStack tidyIcon = new ItemStack(Material.GOLD_NUGGET);
            tidyIcon.editMeta(meta -> {
                meta.displayName(MM.deserialize("<gold>ᴛɪᴅʏ ᴄᴏɪɴs")
                        .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
                meta.lore(List.of(
                        MM.deserialize("<gray>Combine coin stacks into fresh stacks under today's mark.")
                                .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false)
                ));
            });
            gui.setItem(tidySlot, Item.builder()
                    .setItemProvider(tidyIcon)
                    .addClickHandler(_ -> {
                        if (actionClose[0]) return;
                        if (!checkCoinsAllowed(player, true)) return;
                        actionClose[0] = true;
                        tidyCoins(player, onClose);
                    })
                    .build());
        }

        // -- Player inventory items (deposit coins / sell items) --
        int invStart = GuiUtil.slotIndex(config, "inventory-items-start");
        if (invStart < 0) invStart = 10; // default: col 1, row 1
        for (int i = 0; i < inventoryItems.size(); i++) {
            final ItemStack invItem = inventoryItems.get(i);
            final boolean isCoin = CoinUtil.isCoin(invItem);
            final int slotIdx = invStart + i / 7 * 9 + i % 7;
            if (slotIdx >= 27) break;
            gui.setItem(slotIdx, Item.builder()
                    .setItemProvider(invItem)
                    .addClickHandler(_ -> {
                        if (actionClose[0]) return;
                        if (isCoin && !checkCoinsAllowed(player, false)) return;
                        actionClose[0] = true;

                        if (isCoin) {
                            new ActionGUI(player, invItem, new ActionGUI.ConfirmationCallback() {
                                @Override
                                public void onConfirm(ItemStack confirmed) {
                                    if (!checkCoinsAllowed(player, false)) {
                                        openVault(player, onClose);
                                        return;
                                    }
                                    // Clone before removeItem, which mutates the input stack's amount to the leftover
                                    ItemStack snapshot = confirmed.clone();
                                    // removeItem can consume a partial stack even when it reports leftovers.
                                    if (!player.getInventory().containsAtLeast(snapshot, snapshot.getAmount())) {
                                        openVault(player, onClose);
                                        return;
                                    }
                                    Map<Integer, ItemStack> notRemoved = player.getInventory().removeItem(confirmed);
                                    if (!notRemoved.isEmpty()) {
                                        // Item was dropped before confirming — abort to prevent free deposit
                                        openVault(player, onClose);
                                        return;
                                    }
                                    org.bukkit.Location at = player.getLocation();
                                    WIIC.INSTANCE.getCoinDesk().run(player, () -> deposit(player, snapshot, at),
                                            () -> openVault(player, onClose));
                                }

                                @Override
                                public void onCancel() {
                                    openVault(player, onClose);
                                }
                            }, onClose).open();
                        } else {
                            if (player.getInventory().getItemInOffHand().getType() != Material.AIR) {
                                player.sendMessage(MM.deserialize("<red>You must have an empty off-hand to perform this action!"));
                                actionClose[0] = false;
                                return;
                            }
                            new SellingGUI(player, invItem, new SellingGUI.ConfirmationCallback() {
                                @Override
                                public void onConfirm(ItemStack confirmed) {
                                    // Clone before removeItem, which may modify the input stack's amount to 0
                                    ItemStack snapshot = confirmed.clone();
                                    // removeItem can consume a partial stack even when it reports leftovers.
                                    if (!player.getInventory().containsAtLeast(snapshot, snapshot.getAmount())) {
                                        openVault(player, onClose);
                                        return;
                                    }
                                    Map<Integer, ItemStack> notRemoved = player.getInventory().removeItem(confirmed);
                                    if (!notRemoved.isEmpty()) {
                                        // Item was dropped before confirming — abort to prevent free sell
                                        openVault(player, onClose);
                                        return;
                                    }
                                    Bukkit.getScheduler().runTaskAsynchronously(WIIC.INSTANCE, () -> {
                                        sell(player, snapshot);
                                        Bukkit.getScheduler().runTask(WIIC.INSTANCE, () -> {
                                            // paid already: a crash must not hand the sold goods back
                                            if (player.isConnected()) player.saveData();
                                            openVault(player, onClose);
                                        });
                                    });
                                }

                                @Override
                                public void onCancel() {
                                    openVault(player, onClose);
                                }
                            }, priceAppraiser, soldItemsManager, onClose).open();
                        }
                    })
                    .build());
        }

        String titleStr = WalletConfig.getThemeString(
                player.getUniqueId(), "vault-title", config.getString("title", ""));

        Bukkit.getScheduler().runTask(WIIC.INSTANCE, () ->
                Window.builder()
                        .setViewer(player)
                        .setUpperGui(gui)
                        .setTitle(GuiUtil.title(player, titleStr, Map.of(), gui.getHeight()))
                        .addCloseHandler(_ -> {
                            if (!actionClose[0]) {
                                Bukkit.getScheduler().runTaskLaterAsynchronously(WIIC.INSTANCE, onClose, 5L);
                            }
                            actionClose[0] = false;
                        })
                        .build()
                        .open());
    }

    // -------------------------------------------------------------------------
    // Economy operations
    // -------------------------------------------------------------------------

    private boolean checkCoinsAllowed(Player player, boolean checkPlayerHold) {
        CoinSwitch coinSwitch = WIIC.INSTANCE.getCoinSwitch();
        if (coinSwitch != null && !coinSwitch.isEnabled()) {
            player.sendMessage(MM.deserialize("<red>Coin transactions are temporarily disabled. Your wallet balance, /pay, and shops still work."));
            return false;
        }
        MintBook mintBook = WIIC.INSTANCE.getMintBook();
        if (checkPlayerHold && mintBook != null && mintBook.isPlayerHeld(player.getUniqueId())) {
            player.sendMessage(MM.deserialize("<red>Your coin withdrawals are currently on hold while staff review a coin hold."));
            return false;
        }
        return true;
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
        org.bukkit.Location at = player.getLocation();
        WIIC.INSTANCE.getCoinDesk().run(player, () -> tidy(player, removed, at), () -> openVault(player, onClose));
    }

    private Runnable tidy(Player player, List<ItemStack> removed, org.bukkit.Location at) {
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

        String message = heldCount > 0 ? "<red>" + MintBook.heldNotice(heldCount) : "<green>Coins tidied into fresh stacks.";
        return () -> {
            WIIC.INSTANCE.getCoinDesk().handOver(player, fresh);
            player.sendMessage(MM.deserialize(message));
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
    private Runnable deposit(Player player, ItemStack item, org.bukkit.Location at) {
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

        String copies = heldCount > 0 ? "<red>" + MintBook.heldNotice(heldCount) : null;
        Runnable notice = () -> {
            if (copies != null) player.sendMessage(MM.deserialize(copies));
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
                player.sendMessage(MM.deserialize("<red>Deposit failed. Your verified coins have been returned."));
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
                    player.sendMessage(MM.deserialize("<red>Withdrawal failed. Please contact an administrator.")));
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
            String limit = WIIC.INSTANCE.getConfig().getString("selling-gui.lore.daily-limit", "<gold>ᴅᴀɪʟʏ ʟɪᴍɪᴛ ʀᴇᴀᴄʜᴇᴅ");
            Bukkit.getScheduler().runTask(WIIC.INSTANCE, () -> {
                if (!ItemUtil.giveOrDrop(player, item)) {
                    WIIC.INSTANCE.getLogger().severe("OWED: " + item.getType() + " x" + item.getAmount()
                            + " to " + player.getName() + " (" + player.getUniqueId()
                            + ") — sale refused over the daily limit and they had already left");
                    return;
                }
                player.sendMessage(MM.deserialize(limit));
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
                    player.sendMessage(MM.deserialize("<red>Transaction failed — your items have been returned."));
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
