package dev.ua.ikeepcalm.wiic.domain.shop.model.source;

import dev.ua.ikeepcalm.wiic.domain.shop.model.ShopCatalog;

/**
 * Top-level catalogue grouping for {@code /shop}. Every included material is
 * assigned exactly one category by {@link ShopCatalog}; {@code pricing.category-prices} in
 * {@code shop.yml} goes by {@link #name()}, the card in the shop window by {@link #configKey()}.
 */
public enum ShopCategory {
    WOOD,
    STONE,
    COLOR,
    NATURE,
    NETHER_END,
    DECORATION,
    MISC;

    public String configKey() {
        return name().toLowerCase();
    }
}
