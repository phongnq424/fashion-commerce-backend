package com.fashioncommerce.fashioncommercebackend.review;

import com.fashioncommerce.fashioncommercebackend.common.asset.CloudinaryMediaStorage;
import com.fashioncommerce.fashioncommercebackend.common.asset.MediaUploadService.MediaResponse;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

@Service
public class ReviewMediaService {
    private final ReviewRepository reviews;
    private final CloudinaryMediaStorage storage;

    public ReviewMediaService(ReviewRepository reviews, CloudinaryMediaStorage storage) {
        this.reviews = reviews;
        this.storage = storage;
    }

    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'review.create_own', #buyerId)")
    public MediaResponse upload(UUID buyerId, UUID orderItemId, MultipartFile file) {
        if (!reviews.ownsDeliveredItem(buyerId, orderItemId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "ORDER_ITEM_NOT_FOUND", "Delivered order item not found");
        }
        String key = storage.uploadReviewImage(buyerId, orderItemId, file);
        return new MediaResponse(key, storage.publicUrl(key));
    }
}
