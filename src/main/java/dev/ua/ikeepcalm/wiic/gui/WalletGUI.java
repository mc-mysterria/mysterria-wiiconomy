package dev.ua.ikeepcalm.wiic.gui;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.config.WalletConfig;
import dev.ua.ikeepcalm.wiic.domain.wallet.services.PriceAppraiser;
import dev.ua.ikeepcalm.wiic.domain.wallet.services.SoldItemsManager;
import dev.ua.ikeepcalm.wiic.gui.window.Menu;
import dev.ua.ikeepcalm.wiic.utils.ChatUtil;
import dev.ua.ikeepcalm.wiic.utils.GuiUtil;
import dev.ua.ikeepcalm.wiic.utils.VaultUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;
import xyz.xenondevs.invui.gui.Gui;
import xyz.xenondevs.invui.item.Item;
import xyz.xenondevs.invui.window.Window;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

/**
 * Main Wallet GUI — the player's hub for balance, stats, and navigation.
 *
 * <p>Fully config-driven via {@code wallet-gui} in {@code config.yml}:
 * <ul>
 *   <li>{@code title}      — MiniMessage string used as the default wallet title
 *       (overridden by the player's chosen theme from {@code settings-gui.themes})</li>
 *   <li>{@code background} — Material name for the glass-pane backdrop</li>
 *   <li>{@code items.*}    — Each item: {@code slot [x,y]}, {@code material},
 *       {@code name}, {@code lore}, {@code item-model}, {@code custom-model-data}</li>
 * </ul>
 *
 * <p>Special item keys:
 * <ul>
 *   <li>{@code balance}  — opens {@link VaultGUI} on click</li>
 *   <li>{@code settings} — opens {@link SettingsGUI} on click</li>
 * </ul>
 */
public class WalletGUI {

    /** When each wallet was opened. */
    public static final Map<Player, Long> playersWithOpenWallets = new HashMap<>();

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final PriceAppraiser priceAppraiser;
    private final SoldItemsManager soldItemsManager;

    public WalletGUI(PriceAppraiser priceAppraiser, SoldItemsManager soldItemsManager) {
        this.priceAppraiser = priceAppraiser;
        this.soldItemsManager = soldItemsManager;
    }

    /** {@code balance} is null when it could not be read. {@code onClose} always runs once the player is done here. */
    public void open(Player player, @Nullable BigDecimal balance, Runnable onClose) {
        ConfigurationSection config = WIIC.INSTANCE.getConfig().getConfigurationSection("wallet-gui");
        if (config == null || balance == null) {
            Menu.refuse(player, ChatUtil.WALLET, config == null ? "wallet-gui section missing in config.yml"
                    : "Your wallet cannot be read right now. Try again later.");
            player.closeInventory();
            onClose.run();
            return;
        }

        // Navigating to VaultGUI / SettingsGUI must not fire onClose
        boolean[] callOnClose = {true};

        Material bg = GuiUtil.backgroundMaterial(config);
        Gui gui = Gui.builder()
                .setStructure(
                        "# # # # # # # # #",
                        "# # # # # # # # #",
                        "# # # # # # # # #")
                .addIngredient('#', GuiUtil.emptyPane(bg))
                .build();

        Map<String, String> extras = Map.of("%balance%", GuiUtil.formatBalance(balance.doubleValue()));
        ConfigurationSection items = config.getConfigurationSection("items");
        if (items != null) {
            for (String key : items.getKeys(false)) {
                ConfigurationSection section = items.getConfigurationSection(key);
                if (section == null) continue;

                int slot = GuiUtil.itemSlot(section);
                if (slot < 0) continue;

                ItemStack item = GuiUtil.createConfigItem(section, player, extras);

                switch (key) {
                    case "balance" ->
                        gui.setItem(slot, Item.builder()
                                .setItemProvider(item)
                                .addClickHandler(_ -> {
                                    if (!callOnClose[0]) return;
                                    callOnClose[0] = false;
                                    new VaultGUI(priceAppraiser, soldItemsManager).openVault(player, onClose);
                                })
                                .build());

                    case "settings" ->
                        gui.setItem(slot, Item.builder()
                                .setItemProvider(item)
                                .addClickHandler(_ -> {
                                    if (!callOnClose[0]) return;
                                    callOnClose[0] = false;
                                    new SettingsGUI(player, () -> reopen(player, onClose)).open();
                                })
                                .build());

                    default ->
                        gui.setItem(slot, Item.builder().setItemProvider(item).build());
                }
            }
        }

        // Resolve title: prefer the player's saved theme; fall back to wallet-gui.title
        String titleStr = resolveTitle(player, config);
        Component title = MM.deserialize(GuiUtil.replacePlaceholders(player, titleStr, extras));

        Window.builder()
                .setViewer(player)
                .setUpperGui(gui)
                .setTitle(title)
                .addCloseHandler(_ -> {
                    if (callOnClose[0]) onClose.run();
                })
                .build()
                .open();
    }

    /**
     * Re-fetches the player's balance asynchronously and reopens the wallet GUI.
     * Used by SettingsGUI to navigate back after a theme change, and by the vault's Back.
     */
    public void reopen(Player player, Runnable onClose) {
        Inventory from = Menu.here(player);
        Bukkit.getScheduler().runTaskAsynchronously(WIIC.INSTANCE, () -> {
            BigDecimal balance = VaultUtil.balance(player.getUniqueId());
            Bukkit.getScheduler().runTask(WIIC.INSTANCE, () -> {
                if (!Menu.left(player, from)) open(player, balance, onClose);
                else onClose.run();
            });
        });
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /**
     * Returns the MiniMessage title string for the given player.
     * Looks up the player's saved theme in {@code settings-gui.themes.<themeId>.wallet-title};
     * falls back to {@code wallet-gui.title} if no theme is saved or the theme entry is missing.
     */
    private static String resolveTitle(Player player, ConfigurationSection walletConfig) {
        String themeId = WalletConfig.getTheme(player.getUniqueId());
        if (!themeId.isEmpty()) {
            ConfigurationSection themeSection = WIIC.INSTANCE.getConfig()
                    .getConfigurationSection("settings-gui.themes." + themeId);
            if (themeSection != null) {
                String themed = themeSection.getString("wallet-title");
                if (themed != null && !themed.isEmpty()) return themed;
            }
        }
        return walletConfig.getString("title", "Wallet");
    }
}
