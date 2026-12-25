package dev.ua.ikeepcalm.wiic.gui.market;

import dev.ua.ikeepcalm.wiic.gui.market.StallArt.Rent;
import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.ArtTest;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StallArtTest extends ArtTest {

    private static final long HOUR = 60L * 60 * 1000;

    private static Art stall(String name, Rent rent, String time, long price, long balance) {
        return StallArt.draw(new StallArt.State(name, rent, time, price, balance));
    }

    @Test
    void everyState() throws IOException {
        Map<String, Art> pictured = new LinkedHashMap<>();
        pictured.put("lwA_stall", stall("icy", Rent.PAID, "6d 3h", 2048, 17325));
        pictured.put("lwA_stall_soon", stall("icy", Rent.SOON, "5h 40m", 2048, 17325));
        pictured.put("lwA_stall_overdue", stall("icy", Rent.OVERDUE, "1d 4h", 2048, 17325));
        pictured.put("lwA_stall_rich", stall("icy", Rent.PAID, "6d 3h", 2048, 44991));
        pictured.put("lwA_stall_poor", stall("icy", Rent.SOON, "5h 40m", 2048, 1290));

        Map<String, Art> more = new HashMap<>();
        for (Rent rent : Rent.values()) {
            for (long balance : new long[]{0, 63, 409_599, 4_095_999, 40_959_999, Integer.MAX_VALUE}) {
                for (long price : new long[]{0, 20480, 999_999}) {
                    more.put(rent + "/" + balance + "/" + price, stall("The Merchant's Corner", rent, "99d 23h", price, balance));
                }
            }
        }
        check("stall", pictured, more);
    }

    @Test
    void warnsInTheLastDay() {
        assertEquals(Rent.PAID, Rent.of(24 * HOUR));
        assertEquals(Rent.SOON, Rent.of(24 * HOUR - 1));
        assertEquals(Rent.OVERDUE, Rent.of(0));
    }

    @Test
    void aLongPurseLosesItsSmallestCoins() {
        long whole = 999L * 4096 + 63 * 64 + 63;
        assertEquals(whole, MarketQuestions.shown(whole));
        assertEquals(1000L * 4096 + 63 * 64, MarketQuestions.shown(1000L * 4096 + 63 * 64 + 63));
    }
}
