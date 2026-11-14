package com.fashioncommerce.fashioncommercebackend.wishlist;

import java.time.Instant;
import java.util.UUID;

public final class WishlistDtos {
    private WishlistDtos() { }

    public record WishlistItemResponse(
            UUID productId, UUID shopId, String productName, String productSlug,
            String primaryImageKey, String primaryImageUrl,
            Long minPriceMinor, Long maxPriceMinor, boolean available, Instant addedAt) { }
}
