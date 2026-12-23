package dev.ua.ikeepcalm.wiic.commands;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.domain.money.model.LedgerLine;
import dev.ua.ikeepcalm.wiic.domain.money.service.CoinSwitch;
import dev.ua.ikeepcalm.wiic.domain.shop.model.ShopCatalog;
import dev.ua.ikeepcalm.wiic.domain.shop.model.ShopEntry;
import dev.ua.ikeepcalm.wiic.domain.shop.service.ShopServices;
import dev.ua.ikeepcalm.wiic.domain.transition.service.VeilService;
import dev.ua.ikeepcalm.wiic.domain.wallet.services.PriceAppraiser;
import dev.ua.ikeepcalm.wiic.utils.CoinUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Level;

public class WiicCommand implements CommandExecutor, TabCompleter {

    private final WIIC plugin;
    private final NamespacedKey originalCostsKey;
    private final NamespacedKey originalResultsKey;
    private final NamespacedKey villagerVersionKey;
    private final VeilService veil;

    public WiicCommand(WIIC plugin) {
        this.plugin = plugin;
        this.originalCostsKey = new NamespacedKey(plugin, "original_costs");
        this.originalResultsKey = new NamespacedKey(plugin, "original_results");
        this.villagerVersionKey = new NamespacedKey(plugin, "version");
        this.veil = new VeilService(plugin);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("wiic.admin")) {
            sender.sendMessage(Component.text("You don't have permission to use this command!")
                    .color(NamedTextColor.RED));
            return true;
        }

        if (args.length == 0) {
            sender.sendMessage(Component.text("Usage: /wiic <reload|restore|debug|version|shop-audit|money|coins|veil>")
                    .color(NamedTextColor.YELLOW));
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "reload":
                plugin.reloadConfig();
                PriceAppraiser.loadConfig();
                if (plugin.getShopServices() != null) {
                    plugin.getShopServices().config().reload();
                    plugin.getShopServices().catalog().rebuild();
                }
                // The Fence's derived prices are built on the catalogue that just changed
                // underneath them, so they have to go with it.
                if (plugin.getMarketModule() != null) {
                    plugin.getMarketModule().getServices().prices().invalidate();
                }
                sender.sendMessage(Component.text("Configuration reloaded!")
                        .color(NamedTextColor.GREEN));
                plugin.getLogger().log(Level.INFO, "Configuration reloaded by " + sender.getName());
                break;

            case "restore":
                restoreVillagerTrades(sender);
                break;

            case "debug":
                boolean currentState = plugin.getConfig().getBoolean("debug.villager-listener", false);
                plugin.getConfig().set("debug.villager-listener", !currentState);
                plugin.saveConfig();
                sender.sendMessage(Component.text("Debug mode ")
                        .color(NamedTextColor.YELLOW)
                        .append(Component.text(!currentState ? "enabled" : "disabled")
                                .color(!currentState ? NamedTextColor.GREEN : NamedTextColor.RED))
                        .append(Component.text("!").color(NamedTextColor.YELLOW)));
                plugin.getLogger().log(Level.INFO, "Debug mode " + (!currentState ? "enabled" : "disabled") + " by " + sender.getName());
                break;

            case "version":
                checkVillagerVersions(sender);
                break;

            case "shop-audit":
                dumpShopAudit(sender);
                break;

            case "money":
                showMoneyFlow(sender, args);
                break;

            case "coins":
                handleCoinsSwitch(sender, args);
                break;

            case "veil":
                if (sender instanceof Player player) {
                    playVeil(player);
                }
                break;

            default:
                sender.sendMessage(Component.text("Usage: /wiic <reload|restore|debug|version|shop-audit|money|coins|veil>")
                        .color(NamedTextColor.YELLOW));
                break;
        }

        return true;
    }

    private void handleCoinsSwitch(CommandSender sender, String[] args) {
        CoinSwitch coinSwitch = plugin.getCoinSwitch();
        if (coinSwitch == null) {
            sender.sendMessage(Component.text("Coin switch is not available.", NamedTextColor.RED));
            return;
        }
        if (args.length < 2 || "status".equalsIgnoreCase(args[1])) {
            String off = coinSwitch.offReason();
            sender.sendMessage(Component.text(off == null ? "Coins are ON." : "Coins are OFF (" + off + ").",
                    off == null ? NamedTextColor.GREEN : NamedTextColor.RED));
            return;
        }
        String mode = args[1].toLowerCase();
        if (!"on".equals(mode) && !"off".equals(mode)) {
            sender.sendMessage(Component.text("Usage: /wiic coins <on|off|status>", NamedTextColor.YELLOW));
            return;
        }
        boolean enable = "on".equals(mode);
        coinSwitch.setEnabled(enable);
        String actor = sender instanceof Player p ? "staff:" + p.getUniqueId() + " " + p.getName() : "console";
        if (plugin.getLedger() != null && plugin.getLedger().isRunning()) {
            plugin.getLedger().write(LedgerLine.of(LedgerLine.Kind.ADMIN)
                    .t(java.time.Instant.now())
                    .actor(actor)
                    .cmd("wiic coins " + mode)
                    .msg("coins switched " + mode));
        }
        sender.sendMessage(Component.text("Coins switched " + mode.toUpperCase() + ".",
                enable ? NamedTextColor.GREEN : NamedTextColor.RED));
    }

    private void playVeil(Player player) {
        veil.close(player, 30);
        Bukkit.getScheduler().runTaskLater(plugin, () -> veil.open(player, 40), 42);
    }

    /**
     * Dumps the full generated {@code /shop} catalogue — every purchasable material with
     * its category, family, and current unit price — to {@code plugins/WIIC/shop-audit.txt}
     * so an admin can review what the automatic classifier picked up after tuning
     * {@code shop.yml}'s allow/deny lists or exclusion rules.
     */
    private void dumpShopAudit(CommandSender sender) {
        ShopServices services = plugin.getShopServices();
        if (services == null) {
            sender.sendMessage(Component.text("Shop is not initialized yet!").color(NamedTextColor.RED));
            return;
        }

        ShopCatalog catalog = services.catalog();
        StringBuilder sb = new StringBuilder();
        sb.append("WIIC shop catalogue audit — ").append(catalog.all().size()).append(" materials\n");
        sb.append(String.format("%-32s %-12s %-16s %10s %7s%n", "MATERIAL", "CATEGORY", "FAMILY", "UNIT PRICE", "SHARDS"));

        List<ShopEntry> entries = new java.util.ArrayList<>(catalog.all());
        entries.sort(java.util.Comparator
                .comparing((ShopEntry e) -> e.category().name())
                .thenComparing(ShopEntry::family)
                .thenComparing(e -> e.material().name()));

        for (ShopEntry entry : entries) {
            long unitPrice = services.pricing().unitPrice(entry.material());
            sb.append(String.format("%-32s %-12s %-16s %10d %7s%n",
                    entry.material().name(), entry.category().name(), entry.family(), unitPrice,
                    catalog.isForShards(entry.material()) ? "yes" : "no"));
        }

        File file = new File(plugin.getDataFolder(), "shop-audit.txt");
        try {
            Files.writeString(file.toPath(), sb.toString(), StandardCharsets.UTF_8);
            sender.sendMessage(Component.text("Wrote " + entries.size() + " catalogue entries to plugins/WIIC/shop-audit.txt")
                    .color(NamedTextColor.GREEN));
        } catch (IOException e) {
            sender.sendMessage(Component.text("Failed to write shop-audit.txt: " + e.getMessage()).color(NamedTextColor.RED));
            plugin.getLogger().warning("Failed to write shop-audit.txt: " + e.getMessage());
        }
    }

    private void showMoneyFlow(CommandSender sender, String[] args) {
        if (plugin.getLedger() == null) {
            sender.sendMessage(Component.text("Money flow log is not running (needs iConomyUnlocked).").color(NamedTextColor.RED));
            return;
        }
        int days;
        try {
            days = args.length > 1 ? Math.clamp(Integer.parseInt(args[1]), 1, 90) : 1;
        } catch (NumberFormatException e) {
            sender.sendMessage(Component.text("Usage: /wiic money [days]").color(NamedTextColor.YELLOW));
            return;
        }
        plugin.getLedger().summarize(days).thenAccept(lines -> Bukkit.getScheduler().runTask(plugin,
                () -> lines.forEach(line -> sender.sendMessage(Component.text(line).color(NamedTextColor.GOLD)))))
                .exceptionally(e -> {
                    plugin.getLogger().warning("Money flow summary failed: " + e);
                    sender.sendMessage(Component.text("Money flow summary failed, see console.").color(NamedTextColor.RED));
                    return null;
                });
    }

    private void restoreVillagerTrades(CommandSender sender) {
        int restoredCount = 0;
        int totalVillagers = 0;

        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (entity instanceof AbstractVillager villager) {
                    totalVillagers++;
                    if (restoreVillagerTrades(villager)) {
                        restoredCount++;
                    }
                }
            }
        }

        sender.sendMessage(Component.text("Restored trades for ")
                .color(NamedTextColor.GREEN)
                .append(Component.text(restoredCount).color(NamedTextColor.YELLOW))
                .append(Component.text(" out of ").color(NamedTextColor.GREEN))
                .append(Component.text(totalVillagers).color(NamedTextColor.YELLOW))
                .append(Component.text(" villagers!").color(NamedTextColor.GREEN)));
        plugin.getLogger().log(Level.INFO, "Restored trades for " + restoredCount + " out of " + totalVillagers + " villagers by " + sender.getName());
    }

    private boolean restoreVillagerTrades(AbstractVillager villager) {
        PersistentDataContainer pdc = villager.getPersistentDataContainer();
        int[] originalCosts = pdc.get(originalCostsKey, PersistentDataType.INTEGER_ARRAY);
        int[] originalResults = pdc.get(originalResultsKey, PersistentDataType.INTEGER_ARRAY);

        if (originalCosts == null || originalResults == null) {
            return false;
        }

        boolean restored = false;
        for (int i = 0; i < Math.min(villager.getRecipeCount(), originalCosts.length); i++) {
            MerchantRecipe recipe = villager.getRecipe(i);
            List<ItemStack> ingredients = recipe.getIngredients();

            // Remove existing coins and emeralds
            ingredients.removeIf(ingredient -> ingredient.getType() == Material.EMERALD
                    || CoinUtil.isCoin(ingredient) || CoinUtil.isVillagerTradeCoin(ingredient));

            // Add back original emerald costs
            int emeralds = originalCosts[i];
            if (emeralds > 64) {
                emeralds -= 64;
                ingredients.add(new ItemStack(Material.EMERALD, 64));
            }
            if (emeralds > 0) {
                ingredients.add(new ItemStack(Material.EMERALD, emeralds));
            }

            // Restore original result if it was emeralds
            ItemStack result = recipe.getResult();
            if ((result.getType() == Material.EMERALD || CoinUtil.isCoin(result) || CoinUtil.isVillagerTradeCoin(result)) && originalResults[i] > 0) {
                result = new ItemStack(Material.EMERALD, originalResults[i]);
            }

            MerchantRecipe newRecipe = new MerchantRecipe(
                    result,
                    recipe.getUses(),
                    recipe.getMaxUses(),
                    recipe.hasExperienceReward(),
                    recipe.getVillagerExperience(),
                    recipe.getPriceMultiplier(),
                    recipe.getDemand(),
                    recipe.getSpecialPrice(),
                    recipe.shouldIgnoreDiscounts()
            );
            newRecipe.setIngredients(ingredients);

            villager.setRecipe(i, newRecipe);
            restored = true;
        }

        if (restored) {
            // Reset version so trades will be re-converted on next interaction
            pdc.set(villagerVersionKey, PersistentDataType.INTEGER, 0);
        }

        return restored;
    }

    private void checkVillagerVersions(CommandSender sender) {
        int currentVersion = plugin.getConfig().getInt("villagers.version");
        int matchingVillagers = 0;
        int outdatedVillagers = 0;
        int unknownVillagers = 0;
        int totalVillagers = 0;

        sender.sendMessage(Component.text("=== Villager Version Report ===")
                .color(NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("Current configuration version: ")
                .color(NamedTextColor.YELLOW)
                .append(Component.text(currentVersion).color(NamedTextColor.GREEN)));
        sender.sendMessage(Component.empty());

        for (World world : Bukkit.getWorlds()) {
            int worldVillagers = 0;
            int worldMatching = 0;
            int worldOutdated = 0;
            int worldUnknown = 0;

            for (Entity entity : world.getEntities()) {
                if (entity instanceof AbstractVillager villager) {
                    totalVillagers++;
                    worldVillagers++;

                    PersistentDataContainer pdc = villager.getPersistentDataContainer();
                    Integer villagerVersion = pdc.get(villagerVersionKey, PersistentDataType.INTEGER);

                    if (villagerVersion == null) {
                        unknownVillagers++;
                        worldUnknown++;
                    } else if (villagerVersion.equals(currentVersion)) {
                        matchingVillagers++;
                        worldMatching++;
                    } else {
                        outdatedVillagers++;
                        worldOutdated++;
                    }
                }
            }

            if (worldVillagers > 0) {
                sender.sendMessage(Component.text("World ")
                        .color(NamedTextColor.GOLD)
                        .append(Component.text(world.getName()).color(NamedTextColor.GOLD))
                        .append(Component.text(":").color(NamedTextColor.YELLOW)));
                sender.sendMessage(Component.text("  Up-to-date: " + worldMatching)
                        .color(NamedTextColor.GREEN));
                sender.sendMessage(Component.text("  Outdated: " + worldOutdated)
                        .color(NamedTextColor.RED));
                sender.sendMessage(Component.text("  Unknown: " + worldUnknown)
                        .color(NamedTextColor.GRAY));
                sender.sendMessage(Component.text("  Total: " + worldVillagers)
                        .color(NamedTextColor.YELLOW));
                sender.sendMessage(Component.empty());
            }
        }

        sender.sendMessage(Component.text("=== Overall Statistics ===")
                .color(NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("Up-to-date villagers: " + matchingVillagers + "/" + totalVillagers)
                .color(NamedTextColor.GREEN));
        sender.sendMessage(Component.text("Outdated villagers: " + outdatedVillagers + "/" + totalVillagers)
                .color(NamedTextColor.RED));
        sender.sendMessage(Component.text("Villagers without version: " + unknownVillagers + "/" + totalVillagers)
                .color(NamedTextColor.GRAY));

        if (outdatedVillagers > 0 || unknownVillagers > 0) {
            sender.sendMessage(Component.empty());
            sender.sendMessage(Component.text("Trades will be updated on next villager interaction.")
                    .color(NamedTextColor.YELLOW));
        }

        plugin.getLogger().log(Level.INFO, "Villager version check by " + sender.getName() + ": " + matchingVillagers + " current, " + outdatedVillagers + " outdated, " + unknownVillagers + " unknown");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return Arrays.asList("reload", "restore", "debug", "version", "shop-audit", "money", "coins", "veil");
        }
        if (args.length == 2 && "coins".equalsIgnoreCase(args[0])) {
            return Arrays.asList("on", "off", "status");
        }
        return null;
    }
}