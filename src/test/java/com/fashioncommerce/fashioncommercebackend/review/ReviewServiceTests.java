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

    private ReviewResponse response(String reply) {
        return new ReviewResponse(reviewId, itemId, productId, shopId, 5, "Great", "Good quality",
                List.of("image/key"), "Buyer", reply, reply == null ? null : Instant.now(),
                Instant.now(), Instant.now());
    }
}
