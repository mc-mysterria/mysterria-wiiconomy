package dev.ua.ikeepcalm.wiic.gui.window;

import dev.ua.ikeepcalm.wiic.gui.market.MarketQuestions;
import dev.ua.ikeepcalm.wiic.gui.shop.ShopArt;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

class DialogTest extends ArtTest {

    private static final int PURSE = 17325;

    private final Map<String, Art> pictured = new LinkedHashMap<>();

    @Test
    void everyState() throws IOException {
        pictured.put("lwA_confirm_coins", ShopArt.confirm(64, 768, PURSE, -1, 0));
        pictured.put("lwA_confirm_shards", ShopArt.confirm(320, 640, PURSE, 128, 204));
        pictured.put("lwA_confirm_poor", ShopArt.confirm(640, 5120, 1290, 1024, 2048));
        pictured.put("lwA_confirm_noshards", ShopArt.confirm(640, 5120, PURSE, 1024, 12));
        pictured.put("lwA_confirm_broke", ShopArt.confirm(640, 5120, 1290, 1024, 12));

        pictured.put("lwA_offer", MarketQuestions.offer(4496, 1, "2d 4h", false, false, PURSE));
        pictured.put("lwA_offer_courier", MarketQuestions.offer(96, 12, "45m", false, true, PURSE));
        pictured.put("lwA_offer_poor", MarketQuestions.offer(4496, 1, "2d 4h", false, false, 1290));
        pictured.put("lwA_offer_own", MarketQuestions.offer(320, 1, "2d 4h", true, false, PURSE));
        pictured.put("lwA_dealer_deal", MarketQuestions.deal(8192, 1, 2, PURSE));
        pictured.put("lwA_dealer_deal_poor", MarketQuestions.deal(8192, 1, 2, 1290));
        pictured.put("lwA_dealer_deal_limit", MarketQuestions.deal(640, 3, 0, PURSE));
        pictured.put("lwA_rent", MarketQuestions.rent("icy", 2048, 7, 0, PURSE));
        pictured.put("lwA_rent_poor", MarketQuestions.rent("icy", 2048, 7, 0, 1290));
        pictured.put("lwA_rent_full", MarketQuestions.rent("cherry", 2048, 7, 1, PURSE));
        pictured.put("lwA_stall_give_up", MarketQuestions.giveUp("icy"));

        Map<String, Art> more = new HashMap<>(Map.of("pay locked", ShopArt.confirm(1, 5120, 0, -1, 0),
                "one coppet", ShopArt.confirm(1, 1, PURSE, -1, 0)));
        for (long balance : new long[]{0, 999L * 4096 + 4095, 9999L * 4096 + 4095, Integer.MAX_VALUE}) {
            more.put("confirm " + balance, ShopArt.confirm(3456, 999_999, balance, 99_999, 2304));
            more.put("offer " + balance, MarketQuestions.offer(999_999, 3456, "29d 23h", false, true, balance));
            more.put("deal " + balance, MarketQuestions.deal(999_999, 999, Integer.MAX_VALUE, balance));
            more.put("rent " + balance, MarketQuestions.rent("The Merchant's Corner", 999_999, 365, 12, balance));
        }
        check("dialog", pictured, more);
    }
}
