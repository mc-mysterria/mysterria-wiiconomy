package dev.ua.ikeepcalm.wiic.domain.shop.model;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShopPricingTest {

    @Test
    void shardPriceRoundsUpAndNeverFallsBelowListPrice() {
        assertEquals(13, ShopPricing.shardPrice(1, 1, 64, 5));
        assertEquals(26, ShopPricing.shardPrice(2, 2, 64, 5));
        assertEquals(1, ShopPricing.shardPrice(1, 1, 1, 5));
        assertEquals(1, ShopPricing.shardPrice(1, 1, 5, 5));
        assertEquals(26, ShopPricing.shardPrice(2, 1, 64, 5));
        assertEquals(103, ShopPricing.shardPrice(2, 8, 64, 5));
    }

    @Test
    void shardsBuyBuildingBlocksButNotMachinesOrRawMaterials() {
        var reader = new InputStreamReader(getClass().getResourceAsStream("/shop.yml"), StandardCharsets.UTF_8);
        List<Pattern> excludes = YamlConfiguration.loadConfiguration(reader).getStringList("shards.exclude-name-patterns")
                .stream().map(Pattern::compile).toList();

        for (String refused : List.of("TNT", "COBWEB", "PISTON", "STICKY_PISTON", "COAL_BLOCK", "LAPIS_BLOCK", "REDSTONE_BLOCK",
                "COPPER_BLOCK", "OXIDIZED_COPPER", "WAXED_COPPER_BLOCK", "WAXED_EXPOSED_COPPER", "NETHER_QUARTZ_ORE")) {
            assertTrue(excludes.stream().anyMatch(p -> p.matcher(refused).find()), refused);
        }
        for (String sold : List.of("STONE_BRICKS", "WHITE_CONCRETE", "OAK_LOG", "CUT_COPPER", "WAXED_EXPOSED_CUT_COPPER",
                "OXIDIZED_COPPER_GRATE", "REDSTONE_LAMP", "NETHER_WART_BLOCK", "CHISELED_BOOKSHELF", "POLISHED_BLACKSTONE", "SEA_LANTERN")) {
            assertFalse(excludes.stream().anyMatch(p -> p.matcher(sold).find()), sold);
        }
    }
}
