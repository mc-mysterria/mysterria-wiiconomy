package dev.ua.ikeepcalm.wiic.gui.shop;

import dev.ua.ikeepcalm.wiic.domain.shop.model.ShopEntry;
import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.Menu;
import dev.ua.ikeepcalm.wiic.utils.ChatUtil;
import dev.ua.ikeepcalm.wiic.utils.CoinUtil;
import dev.ua.ikeepcalm.wiic.utils.GuiUtil;
import lombok.RequiredArgsConstructor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import xyz.xenondevs.invui.gui.Gui;
import xyz.xenondevs.invui.item.Item;
import xyz.xenondevs.invui.window.AnvilWindow;

import java.util.ArrayList;
import java.util.List;

/**
 * Fourth-level {@code /shop} window: how many of a {@link ShopEntry} to buy, by steps, by a ready amount or typed into an
 * anvil. "Continue" hands off to {@link PurchaseConfirmGUI}, the second of the two confirmations before money moves.
 */
@RequiredArgsConstructor
class QuantityGUI {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final ShopVisit visit;
    private final ShopEntry entry;
    private final Runnable onBack;
    private Menu menu;
    private int amount = 1;

    void show() {
        Art art = art();
        menu = new Menu(visit.player, art, "Quantity");
        fill(art);
        menu.open();
    }

    private void change(int to) {
        amount = Math.clamp(to, 1, max());
        Art art = art();
        menu.redraw(art);
        fill(art);
    }

    private int max() {
        return visit.services.config().maxPerPurchase();
    }

    private long each() {
        return visit.services.pricing().unitPrice(entry.material());
    }

    private Art art() {
        return ShopArt.quantity(amount, max(), each(), visit.balance);
    }

    private void fill(Art art) {
        int max = max();
        for (int step : ShopArt.STEPS) {
            step(art.slots("minus_" + step), Material.RED_STAINED_GLASS_PANE, "- " + step, -step,
                    amount > 1, "You cannot buy less than 1.");
            step(art.slots("plus_" + step), Material.LIME_STAINED_GLASS_PANE, "+ " + step, step,
                    amount < max, "You cannot buy more than " + max + " at once.");
        }
        for (int preset : ShopArt.PRESETS) {
            int stacks = preset / entry.material().getMaxStackSize();
            menu.button(art.slots("preset_" + preset), Menu.tip(Material.PAPER, "Exactly " + preset,
                    stacks == 0 ? "Less than a stack" : stacks == 1 ? "1 stack" : stacks + " stacks"), () -> change(preset));
        }
        menu.button(art.slots("type"), Menu.tip(Material.WRITABLE_BOOK, "Type an amount", "Any number from 1 to " + max), () -> {
            menu.finish();
            openTypeAmount();
        });

        String price = "Price each: " + Menu.value(CoinUtil.priceText(each()));
        menu.reading(art.slots("pick"), Menu.tip(Material.PAPER, amount + " x " + entry.displayName(), price));
        menu.item(4, new ItemStack(entry.material()), () -> {});
        menu.reading(art.slots("total"), Menu.tip(Material.GOLD_NUGGET, "Total", total()));

        menu.button(art.slots("back"), Menu.tip(Material.ARROW, "Back", "To the blocks"), () -> {
            menu.finish();
            onBack.run();
        });
        menu.button(art.slots("continue"), Menu.tip(Material.LIME_WOOL, "Continue", "You are asked once more before you pay"),
                () -> visit.refresh(Menu.here(visit.player), () -> {
                    menu.finish();
                    new PurchaseConfirmGUI(visit, entry, amount, this::show).open();
                }));
    }

    private void step(int[] slots, Material material, String name, int by, boolean possible, String reason) {
        if (possible) menu.button(slots, Menu.tip(material, name), () -> change(amount + by));
        else menu.locked(ChatUtil.QUARTERMASTER, slots, Menu.tip(Material.GRAY_STAINED_GLASS_PANE, name, reason), reason);
    }

    private String[] total() {
        long total = each() * amount;
        List<String> lore = new ArrayList<>(List.of(Menu.value(CoinUtil.priceText(total))));
        long shards = visit.services.pricing().shardPrice(entry.material(), amount);
        if (shards >= 0) lore.add("Or Energy Shards: " + Menu.value(shards));
        lore.add("Your balance: " + Menu.value(CoinUtil.priceText(visit.balance)));
        if (total > visit.balance) lore.add("<#ff8a76>More coins than you have");
        return lore.toArray(String[]::new);
    }

    /** Opens a vanilla anvil text field for typing an exact amount. */
    private void openTypeAmount() {
        Player player = visit.player;
        String[] latest = {String.valueOf(amount)};
        long opened = System.nanoTime();

        Gui upperGui = Gui.builder()
                .setStructure("i # r")
                .addIngredient('i', Item.builder().setItemProvider(new ItemStack(Material.PAPER)).build())
                .addIngredient('#', GuiUtil.emptyPane(Material.GRAY_STAINED_GLASS_PANE))
                .addIngredient('r', Item.builder().setItemProvider(new ItemStack(Material.LIME_STAINED_GLASS_PANE))
                        .addClickHandler(_ -> {
                            if (!Menu.settled(opened)) return;
                            int parsed = parseAmount(latest[0]);
                            if (parsed < 1) {
                                String msg = visit.services.config().message("invalid-amount", "<red>Enter a whole number between 1 and %max%.")
                                        .replace("%max%", String.valueOf(max()));
                                ChatUtil.send(player, ChatUtil.QUARTERMASTER, msg);
                                return;
                            }
                            Menu.click(player);
                            amount = Math.min(parsed, max());
                            show();
                        })
                        .build())
                .build();

        AnvilWindow.builder()
                .setViewer(player)
                .setUpperGui(upperGui)
                .setTitle(MM.deserialize("<white>Type an amount"))
                .setTextFieldAlwaysEnabled(true)
                .setResultAlwaysValid(true)
                .addRenameHandler(text -> latest[0] = text)
                .build()
                .open();
    }

    private static int parseAmount(String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
