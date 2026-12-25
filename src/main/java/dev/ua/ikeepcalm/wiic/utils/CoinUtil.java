package dev.ua.ikeepcalm.wiic.utils;

import dev.ua.ikeepcalm.wiic.WIIC;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class CoinUtil {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final DateTimeFormatter LORE_DATE = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);

    // -------------------------------------------------------------------------
    // Coin item constructors
    // -------------------------------------------------------------------------

    public static ItemStack getVerlDor(int amount) {
        ItemStack item = new ItemStack(Material.GOLD_INGOT, amount);
        String name = WIIC.INSTANCE.getConfig().getString("coins.verldor.name", "<yellow>ᴠᴇʀʟ ᴅᴏʀ");
        applyCoinMeta(item, "goldcoin", name, "verlDor");
        return item;
    }

    public static ItemStack getVerlDor() {
        return getVerlDor(1);
    }

    public static ItemStack getLick(int amount) {
        ItemStack item = new ItemStack(Material.GOLD_INGOT, amount);
        String name = WIIC.INSTANCE.getConfig().getString("coins.lick.name", "<gray>ʟɪᴄᴋ");
        applyCoinMeta(item, "silvercoin", name, "lick");
        return item;
    }

    public static ItemStack getLick() {
        return getLick(1);
    }

    public static ItemStack getCoppet(int amount) {
        ItemStack item = new ItemStack(Material.GOLD_INGOT, amount);
        String name = WIIC.INSTANCE.getConfig().getString("coins.coppet.name", "<gold>ᴄᴏᴘᴘᴇᴛ");
        applyCoinMeta(item, "coppercoin", name, "coppet");
        return item;
    }

    public static ItemStack getCoppet() {
        return getCoppet(1);
    }

    /** Fresh coin stack of a ledger type name: {@code verldor}, {@code lick} or {@code coppet}. */
    public static ItemStack getCoin(String type, int amount) {
        return switch (type) {
            case "verldor" -> getVerlDor(amount);
            case "lick" -> getLick(amount);
            case "coppet" -> getCoppet(amount);
            default -> null;
        };
    }

    /** Coppets behind one coin of a ledger type name. */
    public static long coinValue(String type) {
        return switch (type) {
            case "verldor" -> 64L * 64L;
            case "lick" -> 64L;
            case "coppet" -> 1L;
            default -> 0L;
        };
    }

    /** Letter used in a mint mark for a ledger type name. */
    public static String typeCode(String type) {
        return switch (type) {
            case "verldor" -> "V";
            case "lick" -> "L";
            case "coppet" -> "C";
            default -> "?";
        };
    }

    /** Ledger type name for a mint mark's letter. */
    public static String typeFromCode(String code) {
        return switch (code) {
            case "V" -> "verldor";
            case "L" -> "lick";
            case "C" -> "coppet";
            default -> null;
        };
    }

    /**
     * Coin ingredient for villager recipes: sets only display name and item model (no PDC or lore),
     * so Paper 26.4's exact-component matching accepts any marked coin of the same denomination.
     */
    public static ItemStack villagerTradeCoin(String type, int amount) {
        ItemStack item = new ItemStack(Material.GOLD_INGOT, Math.max(1, amount));
        String name;
        String model;
        switch (type) {
            case "verldor" -> {
                name = WIIC.INSTANCE.getConfig().getString("coins.verldor.name", "<yellow>ᴠᴇʀʟ ᴅᴏʀ");
                model = "verlDor";
            }
            case "lick" -> {
                name = WIIC.INSTANCE.getConfig().getString("coins.lick.name", "<gray>ʟɪᴄᴋ");
                model = "lick";
            }
            case "coppet" -> {
                name = WIIC.INSTANCE.getConfig().getString("coins.coppet.name", "<gold>ᴄᴏᴘᴘᴇᴛ");
                model = "coppet";
            }
            default -> {
                return null;
            }
        }
        item.editMeta(meta -> {
            meta.displayName(MM.deserialize(name).decoration(TextDecoration.ITALIC, false));
            meta.setItemModel(new NamespacedKey(WIIC.INSTANCE, model));
        });
        return item;
    }

    /** Identifies a villager recipe coin ingredient (matches either PDC-tagged or model-only coin). */
    public static String villagerCoinType(ItemStack item) {
        if (item == null || item.getType() != Material.GOLD_INGOT || !item.hasItemMeta()) return null;
        String byPdc = coinType(item);
        if (byPdc != null) return byPdc;
        NamespacedKey model = item.getItemMeta().getItemModel();
        if (model == null || !WIIC.getNamespace().equalsIgnoreCase(model.getNamespace())) return null;
        return switch (model.getKey().toLowerCase(Locale.ROOT)) {
            case "verldor" -> "verldor";
            case "lick" -> "lick";
            case "coppet" -> "coppet";
            default -> null;
        };
    }

    public static boolean isVillagerTradeCoin(ItemStack item) {
        return villagerCoinType(item) != null;
    }

    // -------------------------------------------------------------------------
    // Coin detection
    // -------------------------------------------------------------------------

    public static boolean isCoin(ItemStack item) {
        if (item == null || item.getType() != Material.GOLD_INGOT || !item.hasItemMeta()) return false;
        String type = ItemUtil.getType(item);
        if (type == null) return false;
        return switch (type) {
            case "coppercoin", "silvercoin", "goldcoin" -> true;
            default -> false;
        };
    }

    // -------------------------------------------------------------------------
    // Formatted price
    // -------------------------------------------------------------------------

    /**
     * Returns a MiniMessage-parsed {@link Component} representing {@code cost} coppets
     * broken down into VerlDors, Licks, and Coppets.
     * Format strings are read from {@code coins.*.format} in {@code config.yml}.
     */
    public static Component getFormattedPrice(int cost) {
        int verlDors = cost / (64 * 64);
        cost %= 64 * 64;
        int licks = cost / 64;
        cost %= 64;

        if (verlDors == 0 && licks == 0 && cost == 0) {
            String zero = WIIC.INSTANCE.getConfig().getString("coins.zero", "<gray>0 ᴄᴏᴘᴘᴇᴛs");
            return MM.deserialize(zero);
        }

        Component result = Component.empty();
        if (cost > 0) {
            String fmt = WIIC.INSTANCE.getConfig().getString("coins.coppet.format", "<gold>%value% ᴄᴏᴘᴘᴇᴛs");
            result = result.append(Component.space()).append(MM.deserialize(fmt.replace("%value%", String.valueOf(cost))));
        }
        if (licks > 0) {
            String fmt = WIIC.INSTANCE.getConfig().getString("coins.lick.format", "<gray>%value% ʟɪᴄᴋs");
            result = result.append(Component.space()).append(MM.deserialize(fmt.replace("%value%", String.valueOf(licks))));
        }
        if (verlDors > 0) {
            String fmt = WIIC.INSTANCE.getConfig().getString("coins.verldor.format", "<yellow>%value% ᴠᴇʀʟ ᴅᴏʀs");
            result = result.append(Component.space()).append(MM.deserialize(fmt.replace("%value%", String.valueOf(verlDors))));
        }
        return result;
    }

    /** {@link #getFormattedPrice} as plain words, for a tooltip. */
    public static String priceText(long coppets) {
        return PlainTextComponentSerializer.plainText()
                .serialize(getFormattedPrice(Math.clamp(coppets, 0, Integer.MAX_VALUE))).strip();
    }

    // -------------------------------------------------------------------------
    // Mint marks
    // -------------------------------------------------------------------------

    private static NamespacedKey mintKey() {
        return new NamespacedKey(WIIC.INSTANCE, "mint");
    }

    /** The coin's mint mark, or null when it has none (forged or old coin). */
    public static String getMintMark(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(mintKey(), PersistentDataType.STRING);
    }

    /**
     * Stamps a whole stack with a mint mark and sets its lore line. Re-stamping the
     * same stack replaces the old mint line instead of adding another one.
     */
    public static void applyMintMark(ItemStack item, String mark, LocalDate day) {
        if (item == null || mark == null) return;
        String shortMark = shortMark(mark);
        Component loreLine = MM.deserialize("<dark_gray>Mint mark <white>" + shortMark + "</white><dark_gray>, "
                + LORE_DATE.format(day)).decoration(TextDecoration.ITALIC, false);
        item.editMeta(meta -> {
            meta.getPersistentDataContainer().set(mintKey(), PersistentDataType.STRING, mark);
            List<Component> lore = meta.hasLore() && meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
            lore.removeIf(line -> isMintLore(line));
            lore.add(loreLine);
            meta.lore(lore);
        });
    }

    /** Removes the mint mark and its lore line, if present. */
    public static void clearMintMark(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;
        meta.getPersistentDataContainer().remove(mintKey());
        if (meta.hasLore() && meta.lore() != null) {
            List<Component> lore = new ArrayList<>(meta.lore());
            lore.removeIf(CoinUtil::isMintLore);
            meta.lore(lore);
        }
        item.setItemMeta(meta);
    }

    private static boolean isMintLore(Component line) {
        String plain = PlainTextComponentSerializer.plainText().serialize(line);
        return plain.startsWith("Mint mark ");
    }

    /** The last dash-separated part of a mark, e.g. {@code 7f3a09c1} from {@code L-261220-7f3a09c1}. */
    public static String shortMark(String mark) {
        if (mark == null) return "?";
        int dash = mark.lastIndexOf('-');
        return dash >= 0 && dash + 1 < mark.length() ? mark.substring(dash + 1) : mark;
    }

    /** Short ledger/type name for a coin item: verldor, lick or coppet, or null for non-coins. */
    public static String coinType(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        String type = ItemUtil.getType(item);
        if (type == null) return null;
        return switch (type) {
            case "goldcoin" -> "verldor";
            case "silvercoin" -> "lick";
            case "coppercoin" -> "coppet";
            default -> null;
        };
    }

    /** Coppet value of a whole coin stack, or 0 for a non-coin. */
    public static long stackValue(ItemStack item) {
        String type = coinType(item);
        if (type == null) return 0;
        return coinValue(type) * item.getAmount();
    }

    // -------------------------------------------------------------------------
    // Internal helpers
    // -------------------------------------------------------------------------

    /**
     * Sets the PDC type tag, MiniMessage display name (non-italic), and item model
     * on the given coin item.
     */
    private static void applyCoinMeta(ItemStack item, String type, String nameStr, String model) {
        ItemUtil.setType(item, type);
        item.editMeta(meta -> {
            meta.displayName(MM.deserialize(nameStr).decoration(TextDecoration.ITALIC, false));
            meta.setItemModel(new NamespacedKey(WIIC.INSTANCE, model));
        });
    }
}
