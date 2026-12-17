package com.fashioncommerce.fashioncommercebackend.review;

import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ReviewDtos {
    private ReviewDtos() { }

    public record ReviewRequest(
            @Min(1) @Max(5) int rating,
            @Size(max = 180) String title,
            @Size(max = 5000) String body,
            @Size(max = 8) List<@NotBlank @Size(max = 500) String> mediaKeys) { }

    public record SellerReplyRequest(@NotBlank @Size(max = 5000) String reply) { }

    public record ReviewResponse(
            UUID id, UUID orderItemId, UUID productId, UUID shopId,
            int rating, String title, String body, List<String> mediaKeys,
            String buyerDisplayName, String sellerReply, Instant sellerRepliedAt,
            Instant createdAt, Instant updatedAt, String status, String productName, String productImageUrl,
            List<String> mediaUrls) {
        public ReviewResponse(UUID id, UUID orderItemId, UUID productId, UUID shopId, int rating,
                              String title, String body, List<String> mediaKeys, String buyerDisplayName,
                              String sellerReply, Instant sellerRepliedAt, Instant createdAt, Instant updatedAt,
                              String status, String productName, String productImageUrl) {
            this(id, orderItemId, productId, shopId, rating, title, body, mediaKeys, buyerDisplayName,
                    sellerReply, sellerRepliedAt, createdAt, updatedAt, status, productName, productImageUrl, mediaKeys);
        }
        public ReviewResponse(UUID id, UUID orderItemId, UUID productId, UUID shopId, int rating,
                              String title, String body, List<String> mediaKeys, String buyerDisplayName,
                              String sellerReply, Instant sellerRepliedAt, Instant createdAt, Instant updatedAt) {
            this(id, orderItemId, productId, shopId, rating, title, body, mediaKeys, buyerDisplayName,
                    sellerReply, sellerRepliedAt, createdAt, updatedAt, "PUBLISHED", null, null, mediaKeys);
        }
    }

    public record ReviewSummaryResponse(long count, double averageRating, Map<Integer, Long> breakdown) {
        public ReviewSummaryResponse(long count, double averageRating) { this(count, averageRating, Map.of()); }
    }

    public record ProductReviewsResponse(
            ReviewSummaryResponse summary, List<ReviewResponse> items,
            int limit, int offset, boolean hasMore) { }

    public record ShopReviewsResponse(
            UUID shopId, ReviewSummaryResponse summary, List<ReviewResponse> items,
            Integer rating, int limit, int offset, boolean hasMore) { }
}
