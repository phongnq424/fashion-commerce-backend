package com.fashioncommerce.fashioncommercebackend.commerce.returns;

import com.fashioncommerce.fashioncommercebackend.common.asset.CloudinaryMediaStorage;
import com.fashioncommerce.fashioncommercebackend.common.asset.MediaUploadService.MediaResponse;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.ReturnResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;
import java.time.Instant;
import java.util.Set;

@Service
public class ReturnMediaService {
    private final ReturnRepository returns;
    private final ReturnService service;
    private final CloudinaryMediaStorage storage;

    public ReturnMediaService(ReturnRepository returns, ReturnService service, CloudinaryMediaStorage storage) {
        this.returns = returns;
        this.service = service;
        this.storage = storage;
    }

    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'return.request_own', #buyerId)")
    public MediaResponse upload(UUID buyerId, UUID shopOrderId, MultipartFile file) {
        ReturnRepository.ReturnableOrder order = returns.returnableOrder(buyerId, shopOrderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "SHOP_ORDER_NOT_FOUND", "Shop order not found"));
        if (!Set.of("COMPLETED", "RETURNED").contains(order.status()) || order.completedAt() == null
                || order.returnDays() == 0
                || Instant.now().isAfter(order.completedAt().plusSeconds(order.returnDays() * 86_400L))) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "RETURN_NOT_ELIGIBLE", "Return window has ended");
        }
        String key = storage.uploadReturnEvidence(buyerId, shopOrderId, file);
        return new MediaResponse(key, null);
    }

    public MediaResponse buyerUrl(UUID buyerId, UUID returnId, int index) {
        return url(service.buyerDetail(buyerId, returnId), index);
    }

    public MediaResponse shopUrl(UUID shopId, UUID returnId, int index) {
        return url(service.shopDetail(shopId, returnId), index);
    }

    private MediaResponse url(ReturnResponse row, int index) {
        if (index < 0 || index >= row.evidenceKeys().size()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MEDIA_NOT_FOUND", "Return evidence not found");
        }
        String key = row.evidenceKeys().get(index);
        String prefix = "cld:private:fashion-commerce/private/returns/" + row.buyerId() + "/" + row.shopOrderId() + "/";
        if (!key.startsWith(prefix)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MEDIA_NOT_FOUND", "Private evidence not found");
        }
        return new MediaResponse(key, storage.privateDownloadUrl(key));
    }
}
