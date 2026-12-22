package dev.ua.ikeepcalm.wiic.domain.shop.model;

import dev.ua.ikeepcalm.wiic.config.ShopConfig;
import dev.ua.ikeepcalm.wiic.utils.ShardUtil;
import org.bukkit.Material;

/**
 * Resolves the live per-unit price of a catalogued material: the entry's base price
 * (from {@code shop.yml}, see {@link ShopCatalog}) scaled by the current
 * {@link MarketIndex}. Computing the unit price first and multiplying by the amount
 * everywhere guarantees the total a player is quoted always equals unit price × amount
 * exactly — no rounding surprises between the quantity screen and the confirm screen.
 */
public class ShopPricing {

    private final ShopCatalog catalog;
    private final MarketIndex marketIndex;
    private final ShopConfig shopConfig;

    public ShopPricing(ShopCatalog catalog, MarketIndex marketIndex, ShopConfig shopConfig) {
        this.catalog = catalog;
        this.marketIndex = marketIndex;
        this.shopConfig = shopConfig;
    }

    /** Live unit price in coppets, or {@code -1} if the material isn't purchasable. */
    public long unitPrice(Material material) {
        ShopEntry entry = catalog.get(material);
        if (entry == null) return -1;
        double index = marketIndex.currentIndex();
        return Math.max(1, Math.round(Math.ceil(entry.basePrice() * index)));
    }

    /** Live total in coppets for {@code amount} units, or {@code -1} if not purchasable. */
    public long total(Material material, int amount) {
        long unit = unitPrice(material);
        if (unit < 0) return -1;
        return unit * amount;
    }

    public long shardPrice(Material material, int amount) {
        if (!ShardUtil.isAvailable() || !catalog.isForShards(material)) return -1;
        return shardPrice(catalog.get(material).basePrice(), unitPrice(material), amount, shopConfig.coppetsPerShard());
    }

    static long shardPrice(long listPrice, long livePrice, int amount, int coppetsPerShard) {
        return Math.ceilDiv(Math.max(listPrice, livePrice) * amount, coppetsPerShard);
    }
}
