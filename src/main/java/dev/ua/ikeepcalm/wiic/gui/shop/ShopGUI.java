package dev.ua.ikeepcalm.wiic.gui.shop;

import dev.ua.ikeepcalm.wiic.domain.shop.model.source.ShopCategory;
import dev.ua.ikeepcalm.wiic.domain.shop.service.ShopServices;
import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.Menu;
import dev.ua.ikeepcalm.wiic.utils.ChatUtil;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Locale;

/** The first {@code /shop} window: a card per {@link ShopCategory}, the search, the purse and the price index. */
public class ShopGUI {

    private final ShopServices services;

    public ShopGUI(ShopServices services) {
        this.services = services;
    }

    public void open(Player player) {
        ShopVisit visit = new ShopVisit(services, player);
        visit.refresh(Menu.here(player), () -> show(visit));
    }

    private void show(ShopVisit visit) {
        Player player = visit.player;
        String index = String.format(Locale.ROOT, "%.2fx", services.marketIndex().currentIndex());
        Art art = ShopArt.categories(visit.balance, index);
        Menu menu = new Menu(player, art, ShopArt.TITLE);

        for (ShopCategory category : ShopCategory.values()) {
            int[] slots = art.slots(category.configKey());
            if (services.catalog().families(category).isEmpty()) {
                menu.locked(ChatUtil.QUARTERMASTER, slots, tip(category), "Nothing of this kind is for sale.");
                continue;
            }
            menu.button(slots, tip(category), () -> {
                menu.finish();
                new FamilyGUI(visit, category, () -> show(visit)).show();
            });
        }
        menu.button(art.slots("search"), Menu.tip(Material.COMPASS, "Search", "Click to find a block by its name"), () -> {
            menu.finish();
            new ShopSearchGUI(visit, () -> show(visit)).open();
        });
        menu.reading(art.slots("purse"), visit.purse());
        menu.reading(art.slots("index"), Menu.tip(Material.PAPER, "Prices " + index,
                "They rise and fall with", "the wealth of the realm"));
        menu.button(art.slots("close"), Menu.tip(Material.BARRIER, "Close"), () -> {
            menu.finish();
            player.closeInventory();
        });
        menu.open();
    }

    private static ItemStack tip(ShopCategory category) {
        return switch (category) {
            case WOOD -> Menu.tip(Material.OAK_LOG, "Wood", "Planks, logs,", "doors and more");
            case STONE -> Menu.tip(Material.STONE, "Stone", "Bricks, walls,", "stairs and more");
            case COLOR -> Menu.tip(Material.WHITE_CONCRETE, "Color", "Wool, concrete,", "stained glass and more");
            case NATURE -> Menu.tip(Material.GRASS_BLOCK, "Nature", "Dirt, sand,", "leaves and more");
            case NETHER_END -> Menu.tip(Material.NETHERRACK, "Nether and End", "Netherrack, basalt,", "end stone and more");
            case DECORATION -> Menu.tip(Material.LANTERN, "Decoration", "Lanterns, glass,", "chains and more");
            case MISC -> Menu.tip(Material.BOOKSHELF, "Misc", "Everything else");
        };
    }
}
