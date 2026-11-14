package com.fashioncommerce.fashioncommercebackend.wishlist;

import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.wishlist.WishlistDtos.WishlistItemResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class WishlistService {
    private final WishlistRepository wishlists;

    public WishlistService(WishlistRepository wishlists) {
        this.wishlists = wishlists;
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'wishlist.manage_own', #userId)")
    public SliceResponse<WishlistItemResponse> items(UUID userId, int limit, int offset) {
        validatePage(limit, offset);
        List<WishlistItemResponse> rows = wishlists.items(userId, limit + 1, offset);
        boolean hasMore = rows.size() > limit;
        return new SliceResponse<>(hasMore ? rows.subList(0, limit) : rows, limit, offset, hasMore);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'wishlist.manage_own', #userId)")
    public WishlistItemResponse add(UUID userId, UUID productId) {
        if (!wishlists.addableProduct(productId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "WISHLIST_PRODUCT_NOT_FOUND",
                    "Product is not available to add to wishlist");
        }
        UUID wishlistId = wishlists.ensureWishlist(userId);
        wishlists.add(wishlistId, productId);
        return wishlists.item(userId, productId).orElseThrow(() ->
                new IllegalStateException("Wishlist item was not persisted"));
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'wishlist.manage_own', #userId)")
    public void remove(UUID userId, UUID productId) {
        wishlists.remove(userId, productId);
    }

    private static void validatePage(int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PAGINATION_INVALID",
                    "Limit must be 1-100 and offset must be non-negative");
        }
    }
}
