package dev.ua.ikeepcalm.wiic.gui.shop;

import dev.ua.ikeepcalm.wiic.domain.shop.model.ShopCatalog;
import dev.ua.ikeepcalm.wiic.domain.shop.model.ShopEntry;
import dev.ua.ikeepcalm.wiic.domain.shop.model.source.ShopCategory;
import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.Menu;
import dev.ua.ikeepcalm.wiic.utils.GuiUtil;
import lombok.RequiredArgsConstructor;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Second-level {@code /shop} window: the families (variant groups: wood species, dye colors, stone types, ...) within
 * one {@link ShopCategory}, so a player can jump straight to "the 16 wool colors" instead of scrolling every block.
 */
@RequiredArgsConstructor
class FamilyGUI {

    private final ShopVisit visit;
    private final ShopCategory category;
    private final Runnable onBack;

    void show() {
        ShopCatalog catalog = visit.services.catalog();
        // shortcut: three trays hold every family the catalogue knows today, add a page when a category gets more
        List<String> families = catalog.families(category).stream().limit(ShopArt.MOST_FAMILIES).toList();
        String name = GuiUtil.prettify(category.configKey());
        Art art = ShopArt.families(name, families.size(), visit.balance);
        Menu menu = new Menu(visit.player, art, "Market » " + name);

        int[] slots = ShopArt.spread(families.size(), 1);
        for (int i = 0; i < slots.length; i++) {
            String family = GuiUtil.prettify(families.get(i));
            List<ShopEntry> entries = catalog.entries(category, families.get(i));
            ItemStack icon = Menu.tip(new ItemStack(pickIcon(category, entries).material()), family,
                    entries.size() == 1 ? "1 block" : entries.size() + " blocks", "Click to browse");
            menu.item(slots[i], icon, () -> {
                menu.finish();
                new ItemsGUI(visit, "Market » " + family, entries, this::show).show(0);
            });
        }
        menu.button(art.slots("back"), Menu.tip(Material.ARROW, "Back", "To the categories"), () -> {
            menu.finish();
            onBack.run();
        });
        menu.reading(art.slots("purse"), visit.purse());
        menu.open();
    }

    /**
     * Picks the family tile's icon. The alphabetically-first entry is often an
     * accessory (a button, a banner) rather than the block a player thinks of as
     * "the wood" or "the wool" — prefer the representative block for categories
     * where that mismatch is obvious.
     */
    private static ShopEntry pickIcon(ShopCategory category, List<ShopEntry> entries) {
        String preferredSuffix = switch (category) {
            case WOOD -> "_PLANKS";
            case COLOR -> "_WOOL";
            default -> null;
        };
        if (preferredSuffix != null) {
            for (ShopEntry entry : entries) {
                if (entry.material().name().endsWith(preferredSuffix)) return entry;
            }
        }
        return entries.get(0);
    }
}
