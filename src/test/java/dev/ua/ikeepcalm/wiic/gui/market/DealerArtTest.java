package dev.ua.ikeepcalm.wiic.gui.market;

import dev.ua.ikeepcalm.wiic.gui.market.DealerArt.Offer;
import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.ArtTest;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

class DealerArtTest extends ArtTest {

    private static final List<Offer> CURIOS = List.of(new Offer(8192, 1), new Offer(640, 3), new Offer(320, 0),
            new Offer(200, 2), new Offer(4480, 1));

    private static Art list(List<Offer> offers, int page, int pages, String next, int left) {
        return DealerArt.draw(new DealerArt.State(offers, page, pages, next, left));
    }

    @Test
    void everyState() throws IOException {
        Map<String, Art> pictured = new LinkedHashMap<>();
        pictured.put("lwA_dealer", list(CURIOS, 0, 1, "5h 12m", 2));
        pictured.put("lwA_dealer_limit", list(CURIOS.subList(0, 3), 0, 1, "12m", 0));
        pictured.put("lwA_dealer_paged", list(CURIOS, 0, 2, "23h 59m", 2));
        pictured.put("lwA_dealer_paged_last", list(CURIOS.subList(0, 4), 1, 2, "23h 59m", 0));

        Map<String, Art> more = new HashMap<>();
        for (int count = 1; count <= 5; count++) {
            for (int pages = 1; pages <= 2; pages++) {
                for (int left : new int[]{0, 2, 99, Integer.MAX_VALUE}) {
                    for (int stock : new int[]{0, 1, 64, 999}) {
                        for (long price : new long[]{0, 63, 4095, 45055, 1_000_000 - 1}) {
                            List<Offer> offers = Collections.nCopies(count, new Offer(price, stock));
                            more.put(count + "/" + pages + "/" + left + "/" + stock + "/" + price,
                                    list(offers, pages - 1, pages, "29d 23h", left));
                        }
                    }
                }
            }
        }
        check("dealer", pictured, more);
    }
}
