package dev.ua.ikeepcalm.wiic.gui.market;

import dev.ua.ikeepcalm.wiic.config.WalletConfig;
import dev.ua.ikeepcalm.wiic.domain.agora.market.service.MarketServices;
import dev.ua.ikeepcalm.wiic.domain.agora.plots.model.PlotRegion;
import dev.ua.ikeepcalm.wiic.domain.agora.plots.model.PlotRental;
import dev.ua.ikeepcalm.wiic.domain.agora.plots.service.PlotService;
import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.Dialog;
import dev.ua.ikeepcalm.wiic.gui.window.Menu;
import dev.ua.ikeepcalm.wiic.utils.CoinUtil;
import dev.ua.ikeepcalm.wiic.utils.GuiUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;
import xyz.xenondevs.invui.gui.Gui;
import xyz.xenondevs.invui.item.Item;
import xyz.xenondevs.invui.window.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The Plot Warden's board: every configured prestige plot with its status, and the
 * rent / upkeep / hand-back actions for the viewer's own stall.
 *
 * <p>Each screen is its own window (list → rent question, or list → own stall → give-up
 * question), and closing one closes the board. {@link StallArt} and {@link MarketQuestions}
 * draw all but the list (docs/windows.md).
 *
 * <p>Configured via {@code plot-gui} in {@code market.yml}: {@code title},
 * {@code background}, {@code items.back}, and the {@code lore.available} /
 * {@code lore.yours} / {@code lore.taken} templates ({@code %plot% %price% %period%
 * %renter% %expires%}).
 */
public class PlotManageGUI {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final int CONTENT_START = 9;
    private static final int CONTENT_END = 44;
    private static final int BACK_SLOT = 0;
    private static final long DAY_MS = 24L * 60 * 60 * 1000;

    private final MarketServices services;
    private final Runnable onBack;

    public PlotManageGUI(MarketServices services, Runnable onBack) {
        this.services = services;
        this.onBack = onBack;
    }

    // -------------------------------------------------------------------------
    // Plot list
    // -------------------------------------------------------------------------

    public void open(Player player) {
        PlotService plots = services.plots();
        ConfigurationSection config = services.config().guiSection("plot-gui");

        if (!plots.enabled()) {
            player.sendMessage(MM.deserialize(services.config().message("plots-disabled",
                    "<gray>The warden has no stalls to let.")));
            onBack.run();
            return;
        }

        Material bg = WalletConfig.getThemeBackground(player.getUniqueId(), GuiUtil.backgroundMaterial(config));
        Gui gui = Gui.builder()
                .setStructure(
                        "# # # # # # # # #",
                        "# # # # # # # # #",
                        "# # # # # # # # #",
                        "# # # # # # # # #",
                        "# # # # # # # # #")
                .addIngredient('#', GuiUtil.emptyPane(bg))
                .build();

        long opened = System.nanoTime();
        gui.setItem(BACK_SLOT, MarketBrowseGUI.configButton(config, "items.back", player,
                Material.ARROW, "<gray>ʙᴀᴄᴋ", () -> {
                    if (Menu.settled(opened)) onBack.run();
                }));

        int slot = CONTENT_START;
        for (PlotRegion region : plots.allRegions()) {
            if (slot > CONTENT_END) break;
            PlotRental rental = plots.rental(region.id());
            boolean mine = rental != null && rental.renterUuid().equals(player.getUniqueId());
            gui.setItem(slot, Item.builder().setItemProvider(buildIcon(config, region, rental, mine))
                    .addClickHandler(_ -> {
                        if (!Menu.settled(opened)) return;
                        Menu.click(player);
                        if (mine) {
                            openManage(player, region);
                        } else if (rental == null) {
                            openRentConfirm(player, region);
                        } else {
                            Menu.refuse(player, taken(rental));
                        }
                    })
                    .build());
            slot++;
        }

        Window.builder()
                .setViewer(player)
                .setUpperGui(gui)
                .setTitle(GuiUtil.title(player,
                        config != null ? config.getString("title", "Stalls to let") : "Stalls to let", Map.of(), gui.getHeight()))
                .build()
                .open();
    }

    // -------------------------------------------------------------------------
    // Rent confirmation
    // -------------------------------------------------------------------------

    private void openRentConfirm(Player player, PlotRegion region) {
        MarketMenus.withBalance(services, player, balance -> {
            PlotRental rental = services.plots().rental(region.id());
            if (rental != null) {
                Menu.refuse(player, taken(rental));
                open(player);
                return;
            }
            long price = services.config().plotRentPrice();
            int held = services.plots().rentedCount(player.getUniqueId());
            boolean full = held >= services.config().plotMaxPerPlayer();
            long days = services.config().plotPeriodMs() / DAY_MS;

            Art art = MarketQuestions.rent(name(region), price, days, full ? held : 0, balance);
            Menu menu = new Menu(player, art, "Take the Stall?");
            goods(menu, art, region, "For rent");
            menu.reading(art.slots("terms"), Menu.tip(Material.GOLD_NUGGET, "The rent",
                    "<#fff9e6>" + MarketMenus.price(price), "Paid for " + days + (days == 1 ? " day" : " days")));
            menu.reading(art.slots("purse"), MarketMenus.purse(balance));

            long armAt = System.currentTimeMillis() + services.config().confirmArmMs();
            String no = full ? "You hold as many stalls as you may" : balance < price ? "Your purse is too light" : null;
            menu.button(art.slots("rent"), MarketMenus.yes("Rent", "For " + MarketMenus.price(price), no), () -> {
                if (System.currentTimeMillis() < armAt) return;
                menu.finish();
                if (repriced(player, price)) {
                    openRentConfirm(player, region);
                    return;
                }
                Inventory from = MarketMenus.here(player);
                services.plots().rent(player, region.id(), result -> {
                    player.sendMessage(MM.deserialize(rentMessage(result, region)));
                    if (!MarketMenus.left(player, from)) open(player);
                });
            });
            menu.button(art.slots("cancel"), MarketMenus.cancel("Back to the stalls"), () -> {
                menu.finish();
                open(player);
            });
            menu.open();
        });
    }

    // -------------------------------------------------------------------------
    // Manage own plot
    // -------------------------------------------------------------------------

    private void openManage(Player player, PlotRegion region) {
        MarketMenus.withBalance(services, player, balance -> {
            PlotRental rental = services.plots().rental(region.id());
            if (rental == null || !rental.renterUuid().equals(player.getUniqueId())) {
                open(player);
                return;
            }
            showStall(player, region, rental, balance);
        });
    }

    private void showStall(Player player, PlotRegion region, PlotRental rental, long balance) {
        long price = services.config().plotRentPrice();
        long millis = rental.paidUntil() - System.currentTimeMillis();
        StallArt.Rent rent = StallArt.Rent.of(millis);
        if (rent == StallArt.Rent.OVERDUE) millis += services.config().plotGraceMs();
        String time = MarketBrowseGUI.formatRemaining(millis);

        Art art = StallArt.draw(new StallArt.State(name(region), rent, time, price, balance));
        Menu menu = new Menu(player, art, StallArt.TITLE);
        menu.reading(art.slots("stall"), Menu.tip(region.icon(), region.displayName(), "The stall you rent"));
        menu.item(StallArt.GOODS, Menu.tip(region.icon(), region.displayName(), "The stall you rent"), () -> {});
        menu.reading(art.slots("time"), rent == StallArt.Rent.OVERDUE
                ? Menu.tip(Material.CLOCK, "The rent is overdue", "Pay within " + time + " or lose the stall")
                : Menu.tip(Material.CLOCK, "Your rent", "Paid for another " + time));
        menu.reading(art.slots("purse"), MarketMenus.purse(balance));

        long armAt = System.currentTimeMillis() + services.config().confirmArmMs();
        menu.button(art.slots("pay"), MarketMenus.yes("Pay rent", "For " + MarketMenus.price(price),
                balance < price ? "Your purse is too light for " + MarketMenus.price(price) : null), () -> {
            if (System.currentTimeMillis() < armAt) return;
            menu.finish();
            if (repriced(player, price)) {
                openManage(player, region);
                return;
            }
            Inventory from = MarketMenus.here(player);
            services.plots().extend(player, region.id(), result -> {
                player.sendMessage(MM.deserialize(extendMessage(result, region)));
                if (!MarketMenus.left(player, from)) openManage(player, region);
            });
        });
        menu.button(art.slots("give_up"), Menu.tip(Material.BARRIER, "Give up the stall", "Asks once more before it is gone"), () -> {
            menu.finish();
            openGiveUp(player, region);
        });
        menu.button(art.slots("back"), Menu.tip(Material.ARROW, "Back", "To the stalls"), () -> {
            menu.finish();
            open(player);
        });
        menu.open();
    }

    private void openGiveUp(Player player, PlotRegion region) {
        Art art = MarketQuestions.giveUp(name(region));
        Menu menu = new Menu(player, art, "Give Up the Stall?");
        goods(menu, art, region, "The stall you rent");
        menu.reading(art.slots("terms"), Menu.tip(Material.CHEST, "Your goods go to your stash",
                "What you built is cleared away", "Rent you have paid is not returned"));

        long armAt = System.currentTimeMillis() + services.config().confirmArmMs();
        menu.button(art.slots("give_up"), MarketMenus.yes("Give up", "The stall is free for others at once", null), () -> {
            if (System.currentTimeMillis() < armAt) return;
            menu.finish();
            Inventory from = MarketMenus.here(player);
            services.plots().release(player, region.id(), success -> {
                player.sendMessage(MM.deserialize(services.config().message(
                        success ? "plot-released" : "plot-release-failed",
                        success ? "<gray>The warden takes back the keys. Anything you left is in your stash."
                                : "<red>The warden is still settling that stall.")));
                if (!MarketMenus.left(player, from)) open(player);
            });
        });
        menu.button(art.slots("cancel"), MarketMenus.cancel("Back to your stall"), () -> {
            menu.finish();
            openManage(player, region);
        });
        menu.open();
    }

    // -------------------------------------------------------------------------
    // Rendering helpers
    // -------------------------------------------------------------------------

    private static void goods(Menu menu, Art art, PlotRegion region, String lore) {
        menu.reading(art.slots("goods"), Menu.tip(region.icon(), region.displayName(), lore));
        menu.item(Dialog.GOODS, Menu.tip(region.icon(), region.displayName(), lore), () -> {});
    }

    private static String name(PlotRegion region) {
        return MM.stripTags(region.displayName());
    }

    /** A reload changed the rent since the player saw it: they look at the new price before they pay it. */
    private boolean repriced(Player player, long shown) {
        if (services.config().plotRentPrice() == shown) return false;
        Menu.refuse(player, services.config().message("price-changed",
                "<red>The terms shifted while you hesitated — look again."));
        return true;
    }

    private String taken(PlotRental rental) {
        return services.config().message("plot-taken", "<red>That stall belongs to %renter%.")
                .replace("%renter%", rental.renterName());
    }

    private ItemStack buildIcon(@Nullable ConfigurationSection config, PlotRegion region,
                                @Nullable PlotRental rental, boolean mine) {
        ItemStack display = new ItemStack(region.icon());
        Map<String, String> extras = rentExtras(region, rental);
        String loreKey = rental == null ? "lore.available" : (mine ? "lore.yours" : "lore.taken");
        List<String> template = config != null ? config.getStringList(loreKey) : List.of();
        if (template.isEmpty()) template = defaultLore(rental, mine);

        List<String> resolved = template;
        display.editMeta(meta -> {
            meta.displayName(MM.deserialize("<gold>" + region.displayName())
                    .decoration(TextDecoration.ITALIC, false));
            List<Component> lore = new ArrayList<>();
            for (String line : resolved) {
                String text = line;
                for (Map.Entry<String, String> entry : extras.entrySet()) {
                    text = text.replace(entry.getKey(), entry.getValue());
                }
                lore.add(text.isEmpty() ? Component.empty()
                        : MM.deserialize(text).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
        });
        return display;
    }

    private static List<String> defaultLore(@Nullable PlotRental rental, boolean mine) {
        if (rental == null) {
            return List.of("", "<green>ᴀᴠᴀɪʟᴀʙʟᴇ", "<gray>%price% / %period%", "", "<gray>ᴄʟɪᴄᴋ ᴛᴏ ʀᴇɴᴛ");
        }
        if (mine) {
            return List.of("", "<gold>ʏᴏᴜʀ sᴛᴀʟʟ", "<gray>ᴘᴀɪᴅ ꜰᴏʀ %expires%", "", "<gray>ᴄʟɪᴄᴋ ᴛᴏ ᴍᴀɴᴀɢᴇ");
        }
        return List.of("", "<red>ᴛᴀᴋᴇɴ", "<gray>ʀᴇɴᴛᴇᴅ ʙʏ <white>%renter%");
    }

    private Map<String, String> rentExtras(PlotRegion region, @Nullable PlotRental rental) {
        long price = services.config().plotRentPrice();
        String expires = rental != null
                ? MarketBrowseGUI.formatRemaining(rental.paidUntil() - System.currentTimeMillis())
                : "-";
        return Map.of(
                "%plot%", region.displayName(),
                "%price%", MarketBrowseGUI.plain(CoinUtil.getFormattedPrice(MarketBrowseGUI.clampToInt(price))),
                "%period%", services.config().raw().getLong("plots.period-days", 7) + "d",
                "%renter%", rental != null ? rental.renterName() : "-",
                "%expires%", expires);
    }

    private String rentMessage(PlotService.RentResult result, PlotRegion region) {
        return switch (result) {
            case SUCCESS -> services.config().message("plot-rented",
                            "<green>The warden hands you the keys to %plot%.")
                    .replace("%plot%", region.displayName());
            case ALREADY_RENTED -> services.config().message("plot-taken", "<red>That stall belongs to %renter%.")
                    .replace("%renter%", "someone else");
            case MAX_PLOTS -> services.config().message("plot-max", "<red>One stall is all the warden will let you hold.");
            case INSUFFICIENT_FUNDS -> services.config().message("plot-poor", "<red>Your purse is too light for the rent.");
            case IN_PROGRESS -> services.config().message("in-progress", "<red>Finish your current dealing first.");
            case DISABLED, UNKNOWN_PLOT -> services.config().message("plots-disabled",
                    "<gray>The warden has no stalls to let.");
            case ERROR -> services.config().message("market-error",
                    "<red>The market ledgers are in disarray. Try again later.");
        };
    }

    private String extendMessage(PlotService.RentResult result, PlotRegion region) {
        return switch (result) {
            case SUCCESS -> services.config().message("plot-extended",
                            "<green>Upkeep paid. %plot% stays yours.")
                    .replace("%plot%", region.displayName());
            case INSUFFICIENT_FUNDS -> services.config().message("plot-poor", "<red>Your purse is too light for the rent.");
            case IN_PROGRESS -> services.config().message("in-progress", "<red>Finish your current dealing first.");
            default -> services.config().message("market-error",
                    "<red>The market ledgers are in disarray. Try again later.");
        };
    }
}
