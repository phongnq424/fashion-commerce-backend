package com.fashioncommerce.fashioncommercebackend.wishlist;

import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.wishlist.WishlistDtos.WishlistItemResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class WishlistServiceTests {
    private final WishlistRepository wishlists = mock(WishlistRepository.class);
    private WishlistService service;
    private final UUID userId = UUID.randomUUID();
    private final UUID productId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        reset(wishlists);
        service = new WishlistService(wishlists);
    }

    @Test
    void addCreatesDefaultWishlistAndReturnsItem() {
        UUID wishlistId = UUID.randomUUID();
        WishlistItemResponse item = item(productId);
        when(wishlists.addableProduct(productId)).thenReturn(true);
        when(wishlists.ensureWishlist(userId)).thenReturn(wishlistId);
        when(wishlists.item(userId, productId)).thenReturn(Optional.of(item));

        assertThat(service.add(userId, productId)).isSameAs(item);

        verify(wishlists).add(wishlistId, productId);
    }

    @Test
    void unavailableProductIsNotAdded() {
        when(wishlists.addableProduct(productId)).thenReturn(false);

        assertThatThrownBy(() -> service.add(userId, productId))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("WISHLIST_PRODUCT_NOT_FOUND"));
        verify(wishlists, never()).ensureWishlist(any());
    }

    @Test
    void listUsesOneExtraRowToReportNextPage() {
        WishlistItemResponse first = item(UUID.randomUUID());
        WishlistItemResponse second = item(UUID.randomUUID());
        when(wishlists.items(userId, 2, 0)).thenReturn(List.of(first, second));

        var result = service.items(userId, 1, 0);

        assertThat(result.items()).containsExactly(first);
        assertThat(result.hasMore()).isTrue();
        assertThat(result.limit()).isEqualTo(1);
    }

    @Test
    void removeIsIdempotent() {
        service.remove(userId, productId);
        service.remove(userId, productId);

        verify(wishlists, times(2)).remove(userId, productId);
    }

    private WishlistItemResponse item(UUID id) {
        return new WishlistItemResponse(id, UUID.randomUUID(), "Product", "product",
                "image.jpg", "https://cdn.example/image.jpg", 100_000L, 120_000L,
                true, Instant.now());
    }
}
