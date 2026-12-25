package dev.ua.ikeepcalm.wiic.gui.window;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.utils.ChatUtil;
import dev.ua.ikeepcalm.wiic.utils.GuiUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import xyz.xenondevs.invui.gui.Gui;
import xyz.xenondevs.invui.item.Item;
import xyz.xenondevs.invui.window.Window;

import java.util.Arrays;

/**
 * A window drawn by an {@link Art} over the player's own bag (docs/windows.md). Painted buttons are invisible items on
 * every slot of their block; a Bedrock player and a server without Nexo get the items themselves on a plain chest.
 * A click runs on the next tick, never in the window's first moments and never after {@link #finish}.
 */
public class Menu {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final NamespacedKey BLANK = new NamespacedKey("wallet", "invisible_botton");
    private static final NamespacedKey TOOLTIP = new NamespacedKey("wiic", "ledger");
    private static final long SETTLE_NANOS = 300_000_000L;

    private final Player player;
    private final boolean textured;
    private final Gui gui;
    private final Window window;
    private Component shown;
    private Runnable onClose;
    private boolean finished;
    private long opened;

    public Menu(Player player, Art art, String plainTitle) {
        this.player = player;
        this.textured = GuiUtil.textured(player);
        this.gui = Gui.empty(9, art.rows());
        this.shown = textured ? art.component() : Component.text(plainTitle);
        this.window = Window.builder().setViewer(player).setUpperGui(gui).setTitle(shown)
                .addCloseHandler(_ -> leave()).build();
    }

    /** The tooltip of a painted button or reading, in MiniMessage; {@code material} is what a plain chest shows. */
    public static ItemStack tip(Material material, String name, String... lore) {
        return tip(new ItemStack(material), name, lore);
    }

    public static ItemStack tip(ItemStack icon, String name, String... lore) {
        icon.editMeta(meta -> {
            meta.displayName(line("<#f0cc55>" + name));
            meta.lore(Arrays.stream(lore).map(text -> line("<#e3d2a8>" + text)).toList());
        });
        return icon;
    }

    /** A number or a price inside the lore of a {@link #tip}. */
    public static String value(Object value) {
        return "<#fff9e6>" + value + "</#fff9e6>";
    }

    private static Component line(String text) {
        return MM.deserialize(text).decoration(TextDecoration.ITALIC, false);
    }

    /** A button painted into the art; it clicks before {@code action} runs. */
    public void button(int[] slots, ItemStack tip, Runnable action) {
        cover(slots, tip, () -> {
            click(player);
            action.run();
        });
    }

    /** A button that moves money or gives something up: one click only, and none before {@code armMs} have passed. */
    public void decide(int[] slots, ItemStack tip, long armMs, Runnable action) {
        button(slots, tip, () -> {
            if (System.nanoTime() - opened < armMs * 1_000_000) return;
            finish();
            action.run();
        });
    }

    /** A page key; {@code end} is why there is no such page, or null. */
    public void turn(String label, int[] slots, String name, String lore, String end, Runnable action) {
        ItemStack tip = tip(end == null ? Material.ARROW : Material.GRAY_DYE, name, lore);
        if (end == null) button(slots, tip, action);
        else locked(label, slots, tip, end);
    }

    /** A button painted locked: the click says why. */
    public void locked(String label, int[] slots, ItemStack tip, String reason) {
        cover(slots, tip, () -> refuse(player, label, reason));
    }

    /** A painted fact with a tooltip. */
    public void reading(int[] slots, ItemStack tip) {
        cover(slots, tip, () -> click(player));
    }

    /** A real item, shown as it is. */
    public void item(int slot, ItemStack stack, Runnable action) {
        gui.setItem(slot, clickable(stack.clone(), () -> {
            click(player);
            action.run();
        }));
    }

    /** Runs when the player closes the window, unless it was {@link #finish finished}. */
    public void onClose(Runnable onClose) {
        this.onClose = onClose;
    }

    /** Call before a click moves money or opens another window: no other click of this window counts from here on. */
    public void finish() {
        finished = true;
    }

    /** A new picture for the open window; the caller sets the changed buttons as before. */
    public void redraw(Art art) {
        // InvUI sends nothing for a title it already shows
        if (textured && !art.component().equals(shown)) {
            shown = art.component();
            window.setTitle(shown);
        }
    }

    public void open() {
        if (!textured) {
            for (int slot = 0; slot < gui.getSize(); slot++) {
                if (!gui.hasSlotElement(slot)) gui.setItem(slot, Item.simple(GuiUtil.pane(Material.GRAY_STAINED_GLASS_PANE)));
            }
        }
        opened = System.nanoTime();
        window.open();
        if (!window.isOpen()) leave();
    }

    /** What {@code player} looks at now; ask {@link #left} with it once a wait is over. */
    public static Inventory here(Player player) {
        return player.getOpenInventory().getTopInventory();
    }

    public static boolean left(Player player, Inventory from) {
        return !player.isConnected() || !here(player).equals(from);
    }

    /** Back from a closed window a tick later, because InvUI opens nothing while it closes; never over another window. */
    public static void comeBack(Player player, Runnable back) {
        Bukkit.getScheduler().runTask(WIIC.INSTANCE, () -> {
            if (player.isConnected() && !player.isDead() && here(player).getType() == InventoryType.CRAFTING) back.run();
        });
    }

    /** False in the first moments after {@code opened}: a double click must not press what appears under the cursor. */
    public static boolean settled(long opened) {
        return System.nanoTime() - opened > SETTLE_NANOS;
    }

    public static void click(Player player) {
        player.playSound(player, Sound.UI_BUTTON_CLICK, 0.5f, 1f);
    }

    public static void refuse(Player player, String label, String reason) {
        player.playSound(player, Sound.ENTITY_VILLAGER_NO, 0.6f, 1f);
        ChatUtil.send(player, label, reason.startsWith("<") ? reason : "<#FF8080>" + reason);
    }

    private void leave() {
        if (!finished && onClose != null) onClose.run();
        finished = true;
    }

    private void cover(int[] slots, ItemStack tip, Runnable action) {
        Item item = clickable(painted(tip), action);
        if (textured) {
            for (int slot : slots) gui.setItem(slot, item);
        } else {
            gui.setItem(middle(slots), item);
        }
    }

    static int middle(int[] slots) {
        int columns = slots[slots.length - 1] % 9 - slots[0] % 9 + 1;
        return slots[(slots.length / columns - 1) / 2 * columns + columns / 2];
    }

    private ItemStack painted(ItemStack tip) {
        if (!textured) return tip;
        // only the tooltip shows: paper adds nothing of its own to it
        ItemStack blank = tip.withType(Material.PAPER);
        blank.setAmount(1);
        blank.editMeta(meta -> {
            meta.setItemModel(BLANK);
            meta.setTooltipStyle(TOOLTIP);
        });
        return blank;
    }

    private Item clickable(ItemStack stack, Runnable action) {
        return Item.builder().setItemProvider(stack).addClickHandler(click -> {
            if (!click.clickType().isLeftClick() && !click.clickType().isRightClick()) return;
            player.getScheduler().run(WIIC.INSTANCE, _ -> {
                if (window.isOpen() && !finished && settled(opened)) action.run();
            }, null);
        }).build();
    }
}
