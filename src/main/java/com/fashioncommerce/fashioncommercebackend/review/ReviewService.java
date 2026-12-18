package com.fashioncommerce.fashioncommercebackend.review;

import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import com.fashioncommerce.fashioncommercebackend.review.ReviewDtos.*;
import com.fashioncommerce.fashioncommercebackend.review.ReviewRepository.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ReviewService {
    private final ReviewRepository reviews;
    private final NotificationRepository notifications;

    public ReviewService(ReviewRepository reviews, NotificationRepository notifications) {
        this.reviews = reviews;
        this.notifications = notifications;
    }

    @Transactional(readOnly = true)
    public ProductReviewsResponse productReviews(UUID productId, int limit, int offset) {
        return productReviews(productId, null, limit, offset);
    }

    @Transactional(readOnly = true)
    public ProductReviewsResponse productReviews(UUID productId, Integer rating, int limit, int offset) {
        validatePage(limit, offset);
        if (rating != null && (rating < 1 || rating > 5)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "REVIEW_RATING_FILTER_INVALID", "Rating must be between 1 and 5");
        }
        List<ReviewResponse> rows = reviews.publicReviews(productId, rating, limit + 1, offset);
        boolean hasMore = rows.size() > limit;
        return new ProductReviewsResponse(reviews.summary(productId),
                hasMore ? rows.subList(0, limit) : rows, limit, offset, hasMore);
    }

    @Transactional(readOnly = true)
    public ShopReviewsResponse shopReviews(UUID shopId, Integer rating, int limit, int offset) {
        validatePage(limit, offset);
        if (rating != null && (rating < 1 || rating > 5)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "REVIEW_RATING_FILTER_INVALID",
                    "Rating must be between 1 and 5");
        }
        if (!reviews.publicShopExists(shopId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "SHOP_NOT_FOUND", "Shop not found");
        }
        List<ReviewResponse> rows = reviews.publicShopReviews(shopId, rating, limit + 1, offset);
        boolean hasMore = rows.size() > limit;
        return new ShopReviewsResponse(shopId, reviews.shopSummary(shopId),
                hasMore ? rows.subList(0, limit) : rows, rating, limit, offset, hasMore);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'review.manage_own', #buyerId)")
    public List<ReviewResponse> ownForOrder(UUID buyerId, UUID orderId) {
        return reviews.ownForOrder(buyerId, orderId);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'review.create_own', #buyerId)")
    public ReviewResponse create(UUID buyerId, UUID orderItemId, ReviewRequest request) {
        validateMedia(buyerId, orderItemId, request.mediaKeys());
        EligibleItem item = reviews.eligibleItem(buyerId, orderItemId).orElseThrow(() ->
                new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "REVIEW_NOT_ELIGIBLE",
                        "Only a delivered order item that has not been reviewed can be reviewed"));
        UUID reviewId = reviews.create(item, request);
        ReviewResponse created = reviews.review(reviewId).orElseThrow();
        // Báo cho chủ shop và nhân viên có quyền trả lời đánh giá của shop này.
        String product = created.productName() == null ? "sản phẩm của shop" : "\"" + created.productName() + "\"";
        reviews.reviewRecipients(item.shopId()).forEach(recipient -> notifications.create(recipient,
                "REVIEW_CREATED", "Có đánh giá mới " + created.rating() + "★",
                "Khách hàng vừa đánh giá " + created.rating() + " sao cho " + product + ".", Map.of(
                        "reviewId", reviewId.toString(), "shopId", item.shopId().toString(),
                        "productId", item.productId().toString(), "rating", created.rating())));
        return created;
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'review.manage_own', #buyerId)")
    public ReviewResponse update(UUID buyerId, UUID reviewId, ReviewRequest request) {
        ReviewState review = reviews.ownForUpdate(buyerId, reviewId).orElseThrow(ReviewService::notFound);
        if (!"PUBLISHED".equals(review.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "REVIEW_NOT_EDITABLE", "Review is not editable");
        }
        ReviewResponse before = reviews.review(reviewId).orElseThrow(ReviewService::notFound);
        validateMedia(buyerId, before.orderItemId(), request.mediaKeys());
        reviews.update(reviewId, request);
        return reviews.review(reviewId).orElseThrow(ReviewService::notFound);
    }

    private static void validateMedia(UUID buyerId, UUID orderItemId, List<String> keys) {
        if (keys == null) return;
        String prefix = "cld:public:fashion-commerce/public/reviews/" + buyerId + "/" + orderItemId + "/";
        for (String key : keys) {
            if (key.startsWith("cld:") && (!key.startsWith(prefix)
                    || !key.matches("cld:public:[a-zA-Z0-9_./-]+\\.(jpg|png)"))) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "REVIEW_MEDIA_INVALID", "Invalid review image");
            }
        }
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.reviews.reply')")
    public ReviewResponse reply(UUID shopId, UUID reviewId, SellerReplyRequest request) {
        ReviewState review = reviews.shopForUpdate(shopId, reviewId).orElseThrow(ReviewService::notFound);
        if (!"PUBLISHED".equals(review.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "REVIEW_NOT_REPLYABLE", "Review is not replyable");
        }
        reviews.reply(reviewId, request.reply());
        ReviewResponse response = reviews.review(reviewId).orElseThrow(ReviewService::notFound);
        notifications.create(review.buyerId(), "REVIEW_SELLER_REPLIED", "Shop đã phản hồi đánh giá",
                "Shop đã phản hồi đánh giá sản phẩm của bạn.", Map.of(
                        "reviewId", reviewId.toString(), "shopId", shopId.toString(),
                        "productId", response.productId().toString()));
        return response;
    }

    private static void validatePage(int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PAGINATION_INVALID",
                    "Limit must be 1-100 and offset must be non-negative");
        }
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "REVIEW_NOT_FOUND", "Review not found");
    }
}
