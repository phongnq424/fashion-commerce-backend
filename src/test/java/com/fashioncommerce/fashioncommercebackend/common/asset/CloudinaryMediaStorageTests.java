package com.fashioncommerce.fashioncommercebackend.common.asset;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CloudinaryMediaStorageTests {
    private final CloudinaryMediaStorage storage = new CloudinaryMediaStorage("cloudinary://123456:secret@demo");

    @Test void avatarRejectsForgedMimeTypesAndOversizedFilesBeforeNetworkUpload() {
        var owner = java.util.UUID.randomUUID();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> storage.uploadUserAvatar(owner,
                new org.springframework.mock.web.MockMultipartFile("file", "fake.png", "image/png", "not an image".getBytes())))
                .isInstanceOfSatisfying(com.fashioncommerce.fashioncommercebackend.common.exception.ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("IMAGE_FORMAT_INVALID"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> storage.uploadUserAvatar(owner,
                new org.springframework.mock.web.MockMultipartFile("file", "large.jpg", "image/jpeg", new byte[5 * 1024 * 1024 + 1])))
                .isInstanceOfSatisfying(com.fashioncommerce.fashioncommercebackend.common.exception.ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("IMAGE_SIZE_INVALID"));
    }

    @Test
    void publicProductImageUsesHttpsPublicDelivery() {
        String url = storage.publicUrl("cld:public:fashion-commerce/public/shops/shop/products/product/image.jpg");
        assertThat(url).startsWith("https://res.cloudinary.com/demo/image/upload/")
                .contains("/fashion-commerce/public/shops/shop/products/product/image.jpg");
    }

    @Test
    void privateDocumentUsesExpiringAuthenticatedDownload() {
        String url = storage.privateDownloadUrl(
                "cld:private:fashion-commerce/private/sellers/seller/onboarding/id/front/image.png");
        assertThat(url).startsWith("https://api.cloudinary.com/v1_1/demo/image/download?")
                .contains("type=authenticated", "expires_at=")
                .doesNotContain("api_secret");
    }
}
