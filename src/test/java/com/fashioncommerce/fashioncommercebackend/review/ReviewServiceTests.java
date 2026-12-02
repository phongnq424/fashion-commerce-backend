package com.fashioncommerce.fashioncommercebackend.review;

import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import com.fashioncommerce.fashioncommercebackend.review.ReviewDtos.*;
import com.fashioncommerce.fashioncommercebackend.review.ReviewRepository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReviewServiceTests {
    private final ReviewRepository reviews = mock(ReviewRepository.class);
    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private ReviewService service;
    private final UUID buyerId = UUID.randomUUID();
    private final UUID shopId = UUID.randomUUID();
    private final UUID itemId = UUID.randomUUID();
    private final UUID productId = UUID.randomUUID();
    private final UUID reviewId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        reset(reviews, notifications);
        service = new ReviewService(reviews, notifications);
    }

    @Test
    void createsVerifiedReviewForDeliveredItem() {
        ReviewRequest request = new ReviewRequest(5, "Great", "Good quality", List.of("image/key"));
        EligibleItem item = new EligibleItem(itemId, buyerId, productId, shopId);
        ReviewResponse response = response(null);
        when(reviews.eligibleItem(buyerId, itemId)).thenReturn(Optional.of(item));
        when(reviews.create(item, request)).thenReturn(reviewId);
        when(reviews.review(reviewId)).thenReturn(Optional.of(response));

        assertThat(service.create(buyerId, itemId, request)).isSameAs(response);
        verify(reviews).create(item, request);
    }

    @Test
    void rejectsItemThatWasNotDeliveredOrWasAlreadyReviewed() {
        when(reviews.eligibleItem(buyerId, itemId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(buyerId, itemId,
                new ReviewRequest(4, null, null, null)))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("REVIEW_NOT_ELIGIBLE"));
        verify(reviews, never()).create(any(), any());
    }

    @Test
    void sellerReplyNotifiesReviewOwner() {
        ReviewState state = new ReviewState(reviewId, buyerId, shopId, "PUBLISHED");
        ReviewResponse response = response("Thank you");
        when(reviews.shopForUpdate(shopId, reviewId)).thenReturn(Optional.of(state));
        when(reviews.review(reviewId)).thenReturn(Optional.of(response));

        assertThat(service.reply(shopId, reviewId, new SellerReplyRequest("Thank you"))).isSameAs(response);

        verify(reviews).reply(reviewId, "Thank you");
        verify(notifications).create(eq(buyerId), eq("REVIEW_SELLER_REPLIED"),
                anyString(), anyString(), anyMap());
    }

    @Test
    void publicShopReviewsArePagedAndCanBeFilteredByRating() {
        ReviewResponse first = response(null);
        ReviewResponse overflow = response(null);
        ReviewSummaryResponse summary = new ReviewSummaryResponse(7, 4.4);
        when(reviews.publicShopExists(shopId)).thenReturn(true);
        when(reviews.publicShopReviews(shopId, 5, 2, 0)).thenReturn(List.of(first, overflow));
        when(reviews.shopSummary(shopId)).thenReturn(summary);

        ShopReviewsResponse result = service.shopReviews(shopId, 5, 1, 0);

        assertThat(result.items()).containsExactly(first);
        assertThat(result.summary()).isSameAs(summary);
        assertThat(result.hasMore()).isTrue();
        assertThat(result.rating()).isEqualTo(5);
    }

    @Test
    void productRatingFilterKeepsServerTotalsAndLoadsPastTheFirstHundred() {
        var summary = new ReviewSummaryResponse(150, 4.4, Map.of(5, 120L, 4, 30L));
        when(reviews.publicReviews(productId, 5, 6, 100)).thenReturn(List.of(response(null)));
        when(reviews.summary(productId)).thenReturn(summary);
        var result = service.productReviews(productId, 5, 5, 100);
        assertThat(result.summary().breakdown()).containsEntry(5, 120L);
        assertThat(result.summary().count()).isEqualTo(150);
        assertThat(result.items()).hasSize(1);
        verify(reviews).publicReviews(productId, 5, 6, 100);
    }

    @Test
    void ownOrderReviewsComeFromTheServerAndAreScopedToBuyerAndOrder() {
        UUID orderId = UUID.randomUUID();
        when(reviews.ownForOrder(buyerId, orderId)).thenReturn(List.of(response(null)));
        assertThat(service.ownForOrder(buyerId, orderId)).hasSize(1);
        verify(reviews).ownForOrder(buyerId, orderId);
    }

    @Test
    void publicShopReviewsRejectInvalidRatingBeforeQueryingTheShop() {
        assertThatThrownBy(() -> service.shopReviews(shopId, 6, 20, 0))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("REVIEW_RATING_FILTER_INVALID"));
        verifyNoInteractions(reviews);
    }

    private ReviewResponse response(String reply) {
        return new ReviewResponse(reviewId, itemId, productId, shopId, 5, "Great", "Good quality",
                List.of("image/key"), "Buyer", reply, reply == null ? null : Instant.now(),
                Instant.now(), Instant.now());
    }
}
