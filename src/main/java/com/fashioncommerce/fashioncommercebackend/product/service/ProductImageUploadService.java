package com.fashioncommerce.fashioncommercebackend.product.service;

import com.fashioncommerce.fashioncommercebackend.common.asset.CloudinaryMediaStorage;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.product.dto.ProductDtos.AddImageRequest;
import com.fashioncommerce.fashioncommercebackend.product.dto.ProductDtos.ProductResponse;
import com.fashioncommerce.fashioncommercebackend.product.repository.ProductRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

@Service
public class ProductImageUploadService {
    private final ProductRepository products;
    private final ProductService productService;
    private final CloudinaryMediaStorage media;

    public ProductImageUploadService(ProductRepository products, ProductService productService, CloudinaryMediaStorage media) {
        this.products = products;
        this.productService = productService;
        this.media = media;
    }

    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.product.update')")
    public ProductResponse upload(UUID actorId, UUID shopId, UUID productId, long expectedVersion,
                                  String altText, int sortOrder, boolean primary, UUID colorValueId, MultipartFile file) {
        var row = products.row(productId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND", "Product not found"));
        if (!row.shopId().equals(shopId)) throw new ApiException(HttpStatus.NOT_FOUND, "PRODUCT_NOT_FOUND", "Product not found");
        if (row.version() != expectedVersion) throw new ApiException(HttpStatus.CONFLICT, "PRODUCT_VERSION_CONFLICT", "Product version has changed");
        if (products.imageCount(productId) >= 30) throw new ApiException(HttpStatus.CONFLICT, "PRODUCT_IMAGE_LIMIT", "A product may have at most 30 images");
        if (colorValueId != null && !products.colorBelongsToProduct(colorValueId, productId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PRODUCT_IMAGE_COLOR_INVALID", "Colour must belong to this product");
        }
        String key = media.uploadProductImage(shopId, productId, file);
        try {
            return productService.addUploadedImage(actorId, shopId, productId,
                    new AddImageRequest(expectedVersion, key, altText, sortOrder, primary, null, colorValueId));
        } catch (RuntimeException ex) {
            try { media.delete(key); } catch (RuntimeException cleanup) { ex.addSuppressed(cleanup); }
            throw ex;
        }
    }
}
