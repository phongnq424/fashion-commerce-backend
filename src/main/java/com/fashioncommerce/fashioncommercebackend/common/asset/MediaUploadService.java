package com.fashioncommerce.fashioncommercebackend.common.asset;

import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.seller.dto.SellerOnboardingDtos.OnboardingResponse;
import com.fashioncommerce.fashioncommercebackend.seller.service.SellerOnboardingService;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

@Service
public class MediaUploadService {
    private final CloudinaryMediaStorage storage;
    private final SellerOnboardingService onboardings;

    public MediaUploadService(CloudinaryMediaStorage storage, SellerOnboardingService onboardings) {
        this.storage = storage;
        this.onboardings = onboardings;
    }

    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'seller.apply')")
    public MediaResponse uploadApplicantShopImage(UUID userId, String kind, MultipartFile file) {
        requireShopKind(kind);
        String key = storage.uploadShopImage(userId, kind, file);
        return new MediaResponse(key, storage.publicUrl(key));
    }

    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.profile.update')")
    public MediaResponse uploadShopImage(UUID userId, UUID shopId, String kind, MultipartFile file) {
        requireShopKind(kind);
        String key = storage.uploadShopImage(userId, kind, file);
        return new MediaResponse(key, storage.publicUrl(key));
    }

    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'seller.apply')")
    public MediaResponse uploadApplicantDocument(UUID userId, UUID onboardingId, String kind, MultipartFile file) {
        requireDocumentKind(kind);
        onboardings.getOwn(userId, onboardingId);
        String key = storage.uploadDocument(userId, onboardingId, kind, file);
        return new MediaResponse(key, null);
    }

    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'seller.apply')")
    public MediaResponse applicantDocumentUrl(UUID userId, UUID onboardingId, String kind) {
        return documentUrl(onboardings.getOwn(userId, onboardingId), kind);
    }

    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'seller.review')")
    public MediaResponse reviewerDocumentUrl(UUID onboardingId, String kind) {
        return documentUrl(onboardings.moderationGet(onboardingId), kind);
    }

    private MediaResponse documentUrl(OnboardingResponse onboarding, String kind) {
        requireDocumentKind(kind);
        String key = switch (kind) {
            case "registration" -> onboarding.taxProfile() == null ? null : onboarding.taxProfile().registrationDocumentKey();
            case "front" -> onboarding.identityVerification() == null ? null : onboarding.identityVerification().frontDocumentKey();
            case "back" -> onboarding.identityVerification() == null ? null : onboarding.identityVerification().backDocumentKey();
            case "selfie" -> onboarding.identityVerification() == null ? null : onboarding.identityVerification().selfieDocumentKey();
            default -> null;
        };
        if (key == null || !key.startsWith("cld:private:fashion-commerce/private/sellers/"
                + onboarding.applicantUserId() + "/onboarding/" + onboarding.id() + "/" + kind + "/")) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MEDIA_NOT_FOUND", "Private image not found");
        }
        return new MediaResponse(key, storage.privateDownloadUrl(key));
    }

    private static void requireShopKind(String kind) {
        if (!"logo".equals(kind) && !"banner".equals(kind)) invalidKind();
    }

    private static void requireDocumentKind(String kind) {
        if (!"registration".equals(kind) && !"front".equals(kind) && !"back".equals(kind)
                && !"selfie".equals(kind)) invalidKind();
    }

    private static void invalidKind() {
        throw new ApiException(HttpStatus.BAD_REQUEST, "MEDIA_KIND_INVALID", "Unknown image type");
    }

    public record MediaResponse(String storageKey, String url) { }
}
