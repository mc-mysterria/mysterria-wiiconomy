package dev.ua.ikeepcalm.wiic.listeners;

import dev.ua.ikeepcalm.wiic.WIIC;
import dev.ua.ikeepcalm.wiic.domain.money.service.CoinSwitch;
import dev.ua.ikeepcalm.wiic.domain.money.service.MintBook;
import dev.ua.ikeepcalm.wiic.utils.CoinUtil;
import dev.ua.ikeepcalm.wiic.utils.ItemUtil;
import io.papermc.paper.event.player.PlayerPurchaseEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.VillagerAcquireTradeEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Level;

public class VillagerListener implements Listener {

    private final WIIC plugin;

    private final NamespacedKey originalCostsKey;
    private final NamespacedKey originalResultsKey;
    private final NamespacedKey villagerVersionKey;

    public VillagerListener(WIIC plugin) {
        this.plugin = plugin;
        originalCostsKey = new NamespacedKey(plugin, "original_costs");
        originalResultsKey = new NamespacedKey(plugin, "original_results");
        villagerVersionKey = new NamespacedKey(plugin, "version");
    }

    @EventHandler
    public void onVillagerAcquireTrade(VillagerAcquireTradeEvent event) {
        if (plugin.getConfig().getBoolean("debug.villager-listener", false)) {
            plugin.getLogger().log(Level.INFO, "Villager acquiring trade: " + event.getRecipe().getResult().getType());
        }
        saveOriginalCosts(event.getEntity(), event.getRecipe());
        event.setRecipe(convertRecipe(event.getRecipe()));
    }

    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof AbstractVillager villager) {
            int currentVersion = plugin.getConfig().getInt("villagers.version");
            PersistentDataContainer pdc = villager.getPersistentDataContainer();
            if (plugin.getConfig().getBoolean("debug.villager-listener", false)) {
                plugin.getLogger().log(Level.INFO, "Player interacting with villager. Current version: " + currentVersion + ", Villager version: " + pdc.get(villagerVersionKey, PersistentDataType.INTEGER));
            }
            if (!Integer.valueOf(currentVersion).equals(
                    pdc.get(villagerVersionKey, PersistentDataType.INTEGER)
            )) {
                int[] originalCosts = pdc.get(originalCostsKey, PersistentDataType.INTEGER_ARRAY);
                int[] originalResults = pdc.get(originalResultsKey, PersistentDataType.INTEGER_ARRAY);
                if (originalCosts == null || originalResults == null) {
                    originalCosts = new int[0];
                    originalResults = new int[0];
                }

                if (villager.getRecipeCount() > originalCosts.length) {
                    for (int i = originalCosts.length; i < villager.getRecipeCount(); i++) {
                        saveOriginalCosts(villager, villager.getRecipe(i), true);
                    }
                    originalCosts = pdc.get(originalCostsKey, PersistentDataType.INTEGER_ARRAY);
                    originalResults = pdc.get(originalResultsKey, PersistentDataType.INTEGER_ARRAY);
                }

                for (int i = 0; i < villager.getRecipeCount(); i++) {
                    MerchantRecipe recipe = villager.getRecipe(i);
                    List<ItemStack> ingredients = recipe.getIngredients();
                    ingredients.removeIf(ingredient -> ingredient.getType() == Material.EMERALD
                            || CoinUtil.isCoin(ingredient) || CoinUtil.isVillagerTradeCoin(ingredient));
                    int emeralds = 0;

                    if (originalCosts != null) {
                        emeralds = originalCosts[i];
                    }
                    if (emeralds == 0 && ingredients.size() == 1 && ingredients.getFirst().getType().equals(Material.BOOK) && ingredients.getFirst().getAmount() == 1) {
                        emeralds = 64;
                    }
                    if (emeralds > 64) {
                        emeralds -= 64;
                        ingredients.add(new ItemStack(Material.EMERALD, 64));
                    }
                    if (emeralds > 0) {
                        ingredients.add(new ItemStack(Material.EMERALD, emeralds));
                    }
                    ItemStack result = recipe.getResult();
                    if (originalResults != null && (result.getType() == Material.EMERALD || CoinUtil.isCoin(result) || CoinUtil.isVillagerTradeCoin(result)) && originalResults[i] > 0) {
                        result = new ItemStack(Material.EMERALD, originalResults[i]);
                    }

                    recipe = new MerchantRecipe(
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
                    recipe.setIngredients(ingredients);

                    villager.setRecipe(i, convertRecipe(recipe));
                }

                pdc.set(villagerVersionKey, PersistentDataType.INTEGER, currentVersion);
            }
        }
    }

    /** Refuses a trade whose coins can't be verified. Nothing is burned here: another plugin may still cancel it. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onVillagerTrade(PlayerPurchaseEvent event) {
        List<ItemStack> coinRequirements = coinRequirements(event.getTrade());
        if (coinRequirements.isEmpty()) return;

        Player player = event.getPlayer();
        CoinSwitch coinSwitch = plugin.getCoinSwitch();
        if (coinSwitch != null && !coinSwitch.isEnabled()) {
            event.setCancelled(true);
            player.sendMessage(Component.text("Villager coin trades are temporarily disabled.", NamedTextColor.RED));
            return;
        }

        MintBook mintBook = plugin.getMintBook();
        if (mintBook == null || !mintBook.enabled()) return;

        Inventory top = player.getOpenInventory().getTopInventory();
        if (!(top instanceof MerchantInventory merchantInv)) return;

        // The actual marked coins the player placed in slots 0 and 1.
        for (ItemStack req : coinRequirements) {
            String reqType = CoinUtil.villagerCoinType(req);
            if (reqType == null) continue;
            int need = req.getAmount();
            int matchedSlot = findCoinSlot(merchantInv, reqType, need);
            if (matchedSlot < 0) {
                event.setCancelled(true);
                player.sendMessage(Component.text("Valid minted coins are required for this trade.", NamedTextColor.RED));
                return;
            }
            ItemStack placed = merchantInv.getItem(matchedSlot);
            if (placed == null || !CoinUtil.isCoin(placed)) {
                event.setCancelled(true);
                player.sendMessage(Component.text("Unverified coins cannot be used for villager trades.", NamedTextColor.RED));
                return;
            }
            String mark = CoinUtil.getMintMark(placed);
            long copies = placed.getAmount() - mintBook.available(mark, reqType);
            if (copies > 0 && mintBook.available(mark, reqType) < need) {
                event.setCancelled(true);
                int remaining = placed.getAmount() - (int) copies;
                merchantInv.setItem(matchedSlot, remaining <= 0 ? null : placed.asQuantity(remaining));
                mintBook.quarantine(player.getUniqueId(), player.getName(), reqType, mark, copies,
                        "wiic:villager_trade", player.getLocation());
                player.saveData();
                player.sendMessage(Component.text(copies
                        + " coin(s) could not be verified and were held for staff review.", NamedTextColor.RED));
                return;
            }
        }
    }

    /** Burns the coins of a trade that nobody cancelled. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVillagerTradeDone(PlayerPurchaseEvent event) {
        MintBook mintBook = plugin.getMintBook();
        if (mintBook == null || !mintBook.enabled()) return;
        Player player = event.getPlayer();
        if (!(player.getOpenInventory().getTopInventory() instanceof MerchantInventory merchantInv)) return;
        for (ItemStack req : coinRequirements(event.getTrade())) {
            String type = CoinUtil.villagerCoinType(req);
            int slot = type == null ? -1 : findCoinSlot(merchantInv, type, req.getAmount());
            if (slot < 0) continue;
            mintBook.burn(player.getUniqueId(), player.getName(), type, CoinUtil.getMintMark(merchantInv.getItem(slot)),
                    req.getAmount(), "wiic:villager_trade", player.getLocation());
        }
    }

    private static List<ItemStack> coinRequirements(MerchantRecipe recipe) {
        return recipe.getIngredients().stream().filter(CoinUtil::isVillagerTradeCoin).toList();
    }

    private int findCoinSlot(MerchantInventory inv, String coinType, int minAmount) {
        for (int slot = 0; slot <= 1; slot++) {
            ItemStack item = inv.getItem(slot);
            if (item == null || item.getType().isAir()) continue;
            if (coinType.equals(CoinUtil.villagerCoinType(item)) && item.getAmount() >= minAmount) {
                return slot;
            }
        }
        return -1;
    }

    private void saveOriginalCosts(AbstractVillager villager, MerchantRecipe recipe) {
        saveOriginalCosts(villager, recipe, false);
    }

    private void saveOriginalCosts(AbstractVillager villager, MerchantRecipe recipe, boolean ignoreCurrentCount) {
        PersistentDataContainer pdc = villager.getPersistentDataContainer();

        if (!pdc.has(villagerVersionKey)) {
            pdc.set(villagerVersionKey, PersistentDataType.INTEGER, plugin.getConfig().getInt("villagers.version"));
        }

        int[] costsArray = pdc.get(originalCostsKey, PersistentDataType.INTEGER_ARRAY);
        int[] resultsArray = pdc.get(originalResultsKey, PersistentDataType.INTEGER_ARRAY);

        if (costsArray != null && resultsArray != null && (villager.getRecipeCount() == costsArray.length || ignoreCurrentCount)) {
            costsArray = Arrays.copyOf(costsArray, costsArray.length + 1);
            resultsArray = Arrays.copyOf(resultsArray, resultsArray.length + 1);
        } else {
            costsArray = new int[1];
            resultsArray = new int[1];
        }

        for (ItemStack item : recipe.getIngredients()) {
            costsArray[costsArray.length - 1] += convertToEmeralds(item);
        }
        resultsArray[resultsArray.length - 1] = convertToEmeralds(recipe.getResult());

        pdc.set(originalCostsKey, PersistentDataType.INTEGER_ARRAY, costsArray);
        pdc.set(originalResultsKey, PersistentDataType.INTEGER_ARRAY, resultsArray);
    }

    private MerchantRecipe convertRecipe(MerchantRecipe recipe) {
        ItemStack result = recipe.getResult();
        List<ItemStack> ingredients = recipe.getIngredients();

        boolean useCoins = !plugin.getConfig().getBoolean("villagers.use-coins-only-for-rare-items") || isRare(result.getType());
        if (plugin.getConfig().getBoolean("debug.villager-listener", false)) {
            plugin.getLogger().log(Level.INFO, "Converting recipe for " + result.getType() + ". Use coins: " + useCoins + " (isRare: " + isRare(result.getType()) + ")");
        }

        if (useCoins) {
            int emeralds = 0;
            for (ItemStack item : new ArrayList<>(ingredients)) {
                if (item.getType() == Material.EMERALD) {
                    emeralds += item.getAmount();
                    ingredients.remove(item);
                }
            }

//            if (emeralds > 0) {
//                float priceMultiplier = recipe.getPriceMultiplier();
//                int demand = recipe.getDemand();
//                int specialPrice = recipe.getSpecialPrice();
//
//                emeralds = Math.max(1, Math.round(emeralds * priceMultiplier + demand + specialPrice));
//            }

            int coppets = emeraldsToCoppets(emeralds);
            if (ingredients.isEmpty()) {
                int licks = coppets / 64;
                if (licks > 0) {
                    ingredients.add(CoinUtil.villagerTradeCoin("lick", licks));
                }

                coppets = coppets % 64;
                if (coppets > 0) {
                    ingredients.add(CoinUtil.villagerTradeCoin("coppet", coppets));
                }
            } else if (ingredients.size() == 1 && coppets > 0) {
                // Only one ingredient slot is left, so the price has to fit in a single coin
                // stack and cannot be split into licks-plus-remainder. Round *up* to the next
                // representable amount: rounding to nearest silently shaves up to 31 coppets
                // off the emerald-equivalent cost, which is value handed out for free.
                if (coppets <= 64) {
                    ingredients.addFirst(CoinUtil.villagerTradeCoin("coppet", coppets));
                } else {
                    int licks = Math.ceilDiv(coppets, 64);
                    if (licks <= 64) {
                        ingredients.addFirst(CoinUtil.villagerTradeCoin("lick", licks));
                    } else {
                        ingredients.addFirst(CoinUtil.villagerTradeCoin("verldor", Math.min(64, Math.ceilDiv(licks, 64))));
                    }
                }
            }
        }

        if (plugin.getConfig().getBoolean("villagers.convert-trade-results") && result.getType() == Material.EMERALD) {
            int coppets = emeraldsToCoppets(result.getAmount());
            if (coppets >= 64) {
                result = CoinUtil.getLick((int) Math.round(coppets / 64.0));
            } else {
                result = CoinUtil.getCoppet(coppets);
            }
        }

        recipe = new MerchantRecipe(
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
        recipe.setIngredients(ingredients);

        return recipe;
    }

    private int emeraldsToCoppets(int emeralds) {
        if (emeralds == 0) {
            return 0;
        }
        int coppets = (int) Math.round(emeralds * plugin.getConfig().getDouble("villagers.emeralds-to-coppets-multiplier"));
        if (coppets == 0) {
            return 1;
        }
        return coppets;
    }

    private int convertToEmeralds(ItemStack item) {
        if (item.getType() == Material.EMERALD) {
            return item.getAmount();
        }
        final String coinType = CoinUtil.villagerCoinType(item);
        double mult = plugin.getConfig().getDouble("villagers.emeralds-to-coppets-multiplier", 1.0);
        if (mult <= 0) mult = 1.0;
        if ("coppet".equals(coinType)) {
            return (int) Math.round(item.getAmount() / mult);
        }
        if ("lick".equals(coinType)) {
            return (int) Math.round(item.getAmount() * 64 / mult);
        }
        if ("verldor".equals(coinType)) {
            return (int) Math.round(item.getAmount() * 4096 / mult);
        }
        return 0;
    }

    private boolean isRare(Material material) {
        return material == Material.ENCHANTED_BOOK || material.getMaxDurability() != 0;
    }
}
