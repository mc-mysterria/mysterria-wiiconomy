package dev.ua.ikeepcalm.wiic.gui;

import dev.ua.ikeepcalm.wiic.gui.VaultArt.Coins;
import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.ArtTest;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class VaultArtTest extends ArtTest {

    private static final long[] SOME = {2, 14, 37};

    private static VaultArt vault(String theme, long[] wallet, int coinStacks, int sellStacks, Coins coins) {
        return new VaultArt(new VaultArt.State(theme, wallet, coinStacks, sellStacks, coins));
    }

    @Test
    void everyState() throws IOException {
        Map<String, Art> pictured = new LinkedHashMap<>();
        pictured.put("lwA_vault", vault("bronze", SOME, 4, 9, Coins.ON).art);
        pictured.put("lwA_vault_golden", vault("golden", SOME, 2, 3, Coins.ON).art);
        pictured.put("lwA_vault_black", vault("black", new long[]{0, 63, 5}, 1, 9, Coins.ON).art);
        pictured.put("lwA_vault_sell_only", vault("bronze", SOME, 0, 3, Coins.ON).art);
        pictured.put("lwA_vault_nothing", vault("bronze", new long[3], 0, 0, Coins.ON).art);
        pictured.put("lwA_vault_coins_only", vault("bronze", new long[]{0, 3, 20}, 3, 0, Coins.ON).art);
        pictured.put("lwA_vault_overflow", vault("bronze", new long[]{12, 63, 63}, 9, 17, Coins.ON).art);
        pictured.put("lwA_vault_hold", vault("bronze", SOME, 4, 2, Coins.HELD).art);
        pictured.put("lwA_vault_off", vault("bronze", SOME, 4, 2, Coins.OFF).art);
        pictured.put("lwA_vault_rich", vault("bronze", new long[]{24, 63, 63}, 3, 7, Coins.ON).art);
        pictured.put("lwA_vault_two_coin_rows", vault("bronze", SOME, 11, 17, Coins.ON).art);

        Map<String, Art> more = new HashMap<>();
        long[][] wallets = {{0, 0, 0}, {524_287, 63, 63}, {99_999, 1, 1}, SOME};
        for (String theme : new String[]{"bronze", "golden", "black"}) {
            for (Coins coins : Coins.values()) {
                for (int coinStacks = 0; coinStacks <= 41; coinStacks++) {
                    for (int sellStacks = 0; sellStacks + coinStacks <= 41; sellStacks++) {
                        more.put(theme + coins + coinStacks + "-" + sellStacks,
                                vault(theme, wallets[(coinStacks + sellStacks) % 4], coinStacks, sellStacks, coins).art);
                    }
                }
            }
        }
        check("vault", pictured, more);
    }

    @Test
    void countsWhatDoesNotFit() {
        assertEquals(14, vault("bronze", SOME, 0, 23, Coins.ON).sellSlots.length);
        assertEquals(13, vault("bronze", SOME, 0, 24, Coins.ON).sellSlots.length);
        assertArrayEquals(new int[]{19, 20}, vault("bronze", SOME, 2, 1, Coins.ON).coinSlots);
        assertArrayEquals(new int[]{28}, vault("bronze", SOME, 2, 1, Coins.ON).sellSlots);
        assertEquals(9125, vault("bronze", SOME, 0, 0, Coins.ON).total);
    }
}
