package com.fashioncommerce.fashioncommercebackend.review;

import com.fashioncommerce.fashioncommercebackend.review.ReviewDtos.*;
import com.fashioncommerce.fashioncommercebackend.security.principal.CurrentIdentity;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class ReviewController {
    private final ReviewService service;

    public ReviewController(ReviewService service) {
        this.service = service;
    }

    @GetMapping("/products/{productId}/reviews")
    public ProductReviewsResponse productReviews(
            @PathVariable UUID productId, @RequestParam(required = false) Integer rating,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return service.productReviews(productId, rating, limit, offset);
    }

    @GetMapping("/shops/{shopId}/reviews")
    public ShopReviewsResponse shopReviews(
            @PathVariable UUID shopId, @RequestParam(required = false) Integer rating,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return service.shopReviews(shopId, rating, limit, offset);
    }

    @GetMapping("/orders/{orderId}/reviews")
    public java.util.List<ReviewResponse> ownOrderReviews(Authentication identity, @PathVariable UUID orderId) {
        return service.ownForOrder(userId(identity), orderId);
    }

    @PostMapping("/order-items/{orderItemId}/review")
    @ResponseStatus(HttpStatus.CREATED)
    public ReviewResponse create(Authentication identity, @PathVariable UUID orderItemId,
                                 @Valid @RequestBody ReviewRequest request) {
        return service.create(userId(identity), orderItemId, request);
    }

    @PutMapping("/reviews/{reviewId}")
    public ReviewResponse update(Authentication identity, @PathVariable UUID reviewId,
                                 @Valid @RequestBody ReviewRequest request) {
        return service.update(userId(identity), reviewId, request);
    }

    @PutMapping("/shops/{shopId}/reviews/{reviewId}/reply")
    public ReviewResponse reply(Authentication identity, @PathVariable UUID shopId,
                                @PathVariable UUID reviewId,
                                @Valid @RequestBody SellerReplyRequest request) {
        return service.reply(shopId, reviewId, request);
    }

    private static UUID userId(Authentication identity) {
        return CurrentIdentity.userId(identity).orElseThrow();
    }
}
