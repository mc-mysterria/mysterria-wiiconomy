package dev.ua.ikeepcalm.wiic.gui.market;

import dev.ua.ikeepcalm.wiic.gui.window.Art;
import dev.ua.ikeepcalm.wiic.gui.window.ArtTest;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

class BrowseArtTest extends ArtTest {

    private static Art shelves(String tab, int offers, boolean cheapest, boolean back, boolean previous, boolean next) {
        return BrowseArt.draw(new BrowseArt.State(tab, offers, cheapest, back, previous, next));
    }

    @Test
    void everyState() throws IOException {
        Map<String, Art> pictured = new LinkedHashMap<>();
        pictured.put("lwA_browse", shelves("all", 36, false, true, false, true));
        pictured.put("lwA_browse_cheapest_page2", shelves("weapons", 12, true, true, true, false));
        pictured.put("lwA_browse_few", shelves("weapons", 4, true, true, false, false));
        pictured.put("lwA_browse_empty", shelves("tools", 0, false, true, false, false));
        pictured.put("lwA_browse_clerk", shelves("all", 14, false, false, false, false));

        Map<String, Art> more = new HashMap<>();
        List<String> tabs = new ArrayList<>(BrowseArt.TABS);
        tabs.add(null);
        for (String tab : tabs) {
            for (int offers = 0; offers <= BrowseArt.PER_PAGE; offers++) {
                for (int flags = 0; flags < 16; flags++) {
                    more.put(tab + offers + "-" + flags, shelves(tab, offers, (flags & 1) > 0, (flags & 2) > 0,
                            (flags & 4) > 0, (flags & 8) > 0));
                }
            }
        }
        check("browse", pictured, more);
    }
}
