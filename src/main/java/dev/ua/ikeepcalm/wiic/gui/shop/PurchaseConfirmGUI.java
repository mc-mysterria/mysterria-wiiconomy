package dev.ua.ikeepcalm.wiic.gui.shop;

import dev.ua.ikeepcalm.wiic.config.ShopConfig;
import dev.ua.ikeepcalm.wiic.domain.shop.model.ShopEntry;
import dev.ua.ikeepcalm.wiic.domain.shop.service.PurchaseService;
import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.Dialog;
import dev.ua.ikeepcalm.wiic.gui.window.Menu;
import dev.ua.ikeepcalm.wiic.utils.ChatUtil;
import dev.ua.ikeepcalm.wiic.utils.ShardUtil;
import lombok.RequiredArgsConstructor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import static dev.ua.ikeepcalm.wiic.gui.window.Menu.value;
import static dev.ua.ikeepcalm.wiic.utils.CoinUtil.priceText;

/**
 * Final {@code /shop} question, the second of the two required confirmations (the first being "Continue" on
 * {@link QuantityGUI}). This is the only window that calls {@link PurchaseService}: one button pays with coins, and
 * blocks that Energy Shards can buy get a second button that pays with shards.
 *
 * <p>The pay buttons ignore clicks until {@code limits.confirm-arm-ms} has passed, so a click carried over from the
 * window before cannot land on them, and {@link Menu#decide} lets only the first accepted click through.
 */
@RequiredArgsConstructor
class PurchaseConfirmGUI {

    private final ShopVisit visit;
    private final ShopEntry entry;
    private final int amount;
    private final Runnable onBack;

    void open() {
        Player player = visit.player;
        ShopConfig config = visit.services.config();
        long unitPrice = visit.services.pricing().unitPrice(entry.material());
        if (unitPrice < 0) {
            ChatUtil.send(player, ChatUtil.QUARTERMASTER, config.message("purchase-failed", "<red>Purchase failed — please contact an administrator."));
            onBack.run();
            return;
        }
        long total = unitPrice * amount;
        long shards = visit.services.pricing().shardPrice(entry.material(), amount);
        int carried = shards < 0 ? 0 : ShardUtil.count(player);
        boolean poor = total > visit.balance;
        boolean shardless = shards > carried;

        Art art = ShopArt.confirm(amount, total, visit.balance, shards, carried);
        Menu menu = new Menu(player, art, "Confirm Purchase");
        menu.onClose(() -> Menu.comeBack(player, onBack));

        String goods = amount + " x " + entry.displayName();
        String cost = "Total: " + value(priceText(total));
        String shardCost = "Energy Shards: " + value(shards);
        String carry = "You carry: " + value(carried);
        String each = "Price each: " + value(priceText(unitPrice));
        menu.reading(art.slots("goods"), Menu.tip(Material.PAPER, goods, each));
        menu.item(Dialog.GOODS, Menu.tip(new ItemStack(entry.material()), goods, each), () -> {});
        menu.reading(art.slots("terms"), shards < 0 ? Menu.tip(Material.GOLD_NUGGET, "Price", cost)
                : Menu.tip(Material.GOLD_NUGGET, "Price", cost, "Or " + shardCost));
        menu.reading(art.slots("purse"), shards < 0 ? visit.purse()
                : Menu.tip(Material.BUNDLE, "Your balance", value(priceText(visit.balance)), "Energy Shards you carry: " + value(carried)));

        int[] pay = art.slots(shards < 0 ? "pay" : "coins");
        if (poor) {
            menu.button(pay, Menu.tip(Material.GRAY_WOOL, "Pay with coins", goods, cost, "<#ff8a76>More than you have"),
                    () -> visit.refresh(Menu.here(player), () -> lookAgain(menu, total <= visit.balance,
                            config.message("insufficient-funds", "<red>You don't have enough money for this purchase."))));
        } else {
            menu.decide(pay, Menu.tip(Material.LIME_WOOL, "Pay with coins", goods, cost, "Click to buy"), config.confirmArmMs(), () -> {
                Inventory from = Menu.here(player);
                visit.services.purchaseService().purchase(player, entry.material(), amount, unitPrice,
                        outcome -> settle(from, outcome, false));
            });
        }
        if (shards >= 0 && shardless) {
            menu.button(art.slots("shards"), Menu.tip(Material.GRAY_WOOL, "Pay with Energy Shards", goods, shardCost, "<#ff8a76>" + carry),
                    () -> lookAgain(menu, shards <= ShardUtil.count(player),
                            config.message("insufficient-shards", "<red>You do not carry enough Energy Shards for this purchase.")));
        } else if (shards >= 0) {
            menu.decide(art.slots("shards"), Menu.tip(Material.AMETHYST_SHARD, "Pay with Energy Shards", goods, shardCost, carry, "Click to buy"),
                    config.confirmArmMs(), () -> settle(Menu.here(player), visit.services.purchaseService()
                            .purchaseWithShards(player, entry.material(), amount, shards), true));
        }
        menu.button(art.slots("cancel"), Menu.tip(Material.RED_WOOL, "Cancel", "Back to the quantity"), () -> {
            menu.finish();
            onBack.run();
        });
        menu.open();
    }

    /** A click on a locked way to pay: asks anew if the player can afford it by now, else says why not. */
    private void lookAgain(Menu menu, boolean enough, String refusal) {
        if (!enough) {
            Menu.refuse(visit.player, ChatUtil.QUARTERMASTER, refusal);
            return;
        }
        menu.finish();
        open();
    }

    /** Tells the outcome, and goes back to the quantity only if the player still waits in the window they clicked. */
    private void settle(Inventory from, PurchaseService.PurchaseOutcome outcome, boolean paidInShards) {
        Player player = visit.player;
        ShopConfig config = visit.services.config();
        switch (outcome.result()) {
            case SUCCESS -> {
                String msg = (paidInShards
                        ? config.message("purchase-success-shards", "<green>Bought %amount%x %item%. Energy Shards paid: %total%.")
                        : config.message("purchase-success", "<green>Bought %amount%x %item% for %total%."))
                        .replace("%amount%", String.valueOf(amount))
                        .replace("%item%", entry.displayName())
                        .replace("%total%", paidInShards ? String.valueOf(outcome.chargedTotal()) : priceText(outcome.chargedTotal()));
                ChatUtil.send(player, ChatUtil.QUARTERMASTER, msg);
                if (outcome.droppedStacks() > 0) {
                    ChatUtil.send(player, ChatUtil.QUARTERMASTER, config.message("inventory-full-drop",
                            "<yellow>Your inventory couldn't hold everything — the rest was dropped at your feet."));
                }
            }
            case ALREADY_IN_PROGRESS -> ChatUtil.send(player, ChatUtil.QUARTERMASTER, config.message("in-progress", "<red>Please finish or cancel your current purchase first."));
            case COOLDOWN -> ChatUtil.send(player, ChatUtil.QUARTERMASTER, config.message("cooldown", "<red>Please wait a moment before purchasing again."));
            case PRICE_CHANGED -> ChatUtil.send(player, ChatUtil.QUARTERMASTER, config.message("price-changed", "<red>The price changed while you were confirming — please try again."));
            case INSUFFICIENT_FUNDS -> ChatUtil.send(player, ChatUtil.QUARTERMASTER, config.message("insufficient-funds", "<red>You don't have enough money for this purchase."));
            case INSUFFICIENT_SHARDS -> ChatUtil.send(player, ChatUtil.QUARTERMASTER, config.message("insufficient-shards", "<red>You do not carry enough Energy Shards for this purchase."));
            case PLAYER_OFFLINE -> { /* player already left — refund is logged, nothing to show them */ }
            case NOT_PURCHASABLE, INVALID_AMOUNT, WITHDRAW_FAILED ->
                    ChatUtil.send(player, ChatUtil.QUARTERMASTER, config.message("purchase-failed", "<red>Purchase failed — please contact an administrator."));
        }
        visit.refresh(from, onBack);
    }
}
