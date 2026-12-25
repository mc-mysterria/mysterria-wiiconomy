package dev.ua.ikeepcalm.wiic.gui.shop;

import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.ArtTest;
import dev.ua.ikeepcalm.wiic.gui.window.Dialog;
import dev.ua.ikeepcalm.wiic.gui.window.Dialog.Term;
import net.kyori.adventure.text.format.TextColor;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static dev.ua.ikeepcalm.wiic.gui.window.Art.BAD;
import static dev.ua.ikeepcalm.wiic.gui.window.Art.CREAM;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ShopArtTest extends ArtTest {

    private static final int PURSE = 17325;
    private static final int MAX = 3456;
    private static final long[] BALANCES = {0, 63, PURSE, 44991, 4096L * 131 + 4095, 4096L * 524_287 + 4095};

    private final Map<String, Art> pictured = new LinkedHashMap<>();
    private final Map<String, Art> more = new HashMap<>();

    @Test
    void categories() throws IOException {
        pictured.put("lwA_shop", ShopArt.categories(PURSE, "1.12x"));
        for (long balance : BALANCES) more.put("balance " + balance, ShopArt.categories(balance, "14.00x"));
        check("shop", pictured, more);
    }

    @Test
    void families() throws IOException {
        pictured.put("lwA_family_wood", ShopArt.families("Wood", 13, PURSE));
        pictured.put("lwA_family_colour", ShopArt.families("Color", 16, PURSE));
        pictured.put("lwA_family_stone", ShopArt.families("Stone", 27, PURSE));
        pictured.put("lwA_family_decoration", ShopArt.families("Decoration", 4, PURSE));
        pictured.put("lwA_family_misc", ShopArt.families("Misc", 1, PURSE));
        for (int families = 0; families <= ShopArt.MOST_FAMILIES; families++) {
            more.put("families " + families, ShopArt.families("Nether End", families, BALANCES[families % 6]));
        }
        check("family", pictured, more);
    }

    @Test
    void goods() throws IOException {
        pictured.put("lwA_goods_oak", ShopArt.goods("Market » Oak",
                new long[]{2, 8, 8, 8, 8, 1, 3, 2, 2, 2, 2, 2, 2, 2, 2}, 0, 1, PURSE));
        pictured.put("lwA_goods_paged", ShopArt.goods("Market » Misc",
                new long[]{2, 2, 2, 16, 2, 2, 2, 2, 16, 2, 2, 2, 2, 16, 2, 2, 2, 2}, 1, 12, 44991));
        pictured.put("lwA_goods_long", ShopArt.goods(ShopArt.searchTitle("polished blackstone pressure plate"),
                new long[]{3}, 0, 1, PURSE));
        pictured.put("lwA_goods_few", ShopArt.goods(ShopArt.searchTitle("brick"), new long[]{1, 1, 3, 1, 1}, 0, 1, PURSE));
        for (int count = 0; count <= ShopArt.PAGE; count++) {
            for (long price : new long[]{1, 96, 999, 12_345}) {
                long[] prices = new long[count];
                Arrays.fill(prices, price);
                for (int page = 0; page < 3; page++) {
                    long balance = BALANCES[(count + page) % 6];
                    more.put(count + " for " + price + " on " + page, ShopArt.goods("Market » Misc", prices, page, 3, balance));
                }
                more.put(count + " for " + price, ShopArt.goods("Market » Misc", prices, 0, 1, BALANCES[count % 6]));
            }
        }
        check("goods", pictured, more);
    }

    @Test
    void quantity() throws IOException {
        pictured.put("lwA_quantity", ShopArt.quantity(64, MAX, 2, PURSE));
        pictured.put("lwA_quantity_one", ShopArt.quantity(1, MAX, 2, PURSE));
        pictured.put("lwA_quantity_poor", ShopArt.quantity(MAX, MAX, 16, 1290));
        pictured.put("lwA_quantity_rich", ShopArt.quantity(3455, MAX, 13, 44991));
        for (int amount : new int[]{1, 16, 64, 320, 640, 3455, MAX}) {
            for (long each : new long[]{1, 24, 63, 64, 96, 119, 4095, 5000}) {
                more.put(amount + " for " + each, ShopArt.quantity(amount, MAX, each, 1_000_000));
            }
        }
        check("quantity", pictured, more);
    }

    /** {@code DialogTest} holds the same five titles against the approved pictures. */
    @Test
    void confirm() {
        assertEquals(new Dialog("x 64", true).terms(Term.price(768, CREAM)).purse(PURSE, null, null)
                .buttons("pay", "cancel").title("Confirm Purchase").component(), ShopArt.confirm(64, 768, PURSE, -1, 0).component());
        assertConfirm(320, 640, CREAM, "128", CREAM, PURSE, "204", "coins", "shards");
        assertConfirm(640, 5120, BAD, "1024", CREAM, 1290, "2048", "coins_off", "shards");
        assertConfirm(640, 5120, CREAM, "1024", BAD, PURSE, "12", "coins", "shards_off");
        assertConfirm(640, 5120, BAD, "1024", BAD, 1290, "12", "coins_off", "shards_off");
    }

    private static void assertConfirm(int amount, long total, TextColor price, String shards, TextColor shardPrice,
                                      long balance, String carried, String coins, String pay) {
        assertEquals(new Dialog("x " + amount, true).terms(Term.price(total, price), Term.words("shard", shards, shardPrice))
                        .purse(balance, "shard", carried).buttons(coins, pay, "cancel").title("Confirm Purchase").component(),
                ShopArt.confirm(amount, total, balance, Long.parseLong(shards), Integer.parseInt(carried)).component());
    }

    @Test
    void splitsItemsEvenly() {
        assertArrayEquals(new int[]{2, 3, 5, 6}, ShopArt.spread(4, 1));
        assertArrayEquals(new int[]{0, 1, 2, 3, 5, 6, 7, 8, 19, 20, 21, 22, 23, 24, 25}, ShopArt.spread(15, 2));
        assertEquals(27, ShopArt.spread(27, 1).length);
        assertEquals(0, ShopArt.spread(0, 1).length);
    }

    @Test
    void roundsOnlyWhatDoesNotFit() {
        assertEquals(44991, ShopArt.fit(44991, 80));
        assertEquals(4096L * 524_287 + 63 * 64, ShopArt.fit(4096L * 524_287 + 4095, 82));
        assertEquals(63, ShopArt.fit(63, 10));
    }
}
