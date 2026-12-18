package com.fashioncommerce.fashioncommercebackend.product.controller;

import com.fashioncommerce.fashioncommercebackend.product.dto.ProductDtos.ProductResponse;
import com.fashioncommerce.fashioncommercebackend.product.service.ProductImageUploadService;
import com.fashioncommerce.fashioncommercebackend.security.principal.CurrentIdentity;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/shops/{shopId}/products/{productId}/images")
public class ProductImageUploadController {
    private final ProductImageUploadService uploads;

    public ProductImageUploadController(ProductImageUploadService uploads) {
        this.uploads = uploads;
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ProductResponse upload(Authentication identity, @PathVariable UUID shopId, @PathVariable UUID productId,
                                  @RequestParam long expectedVersion, @RequestParam(defaultValue = "") String altText,
                                  @RequestParam(defaultValue = "0") int sortOrder,
                                  @RequestParam(defaultValue = "false") boolean primary,
                                  @RequestParam(required = false) UUID colorValueId,
                                  @RequestPart("file") MultipartFile file) {
        return uploads.upload(CurrentIdentity.userId(identity).orElseThrow(), shopId, productId,
                expectedVersion, altText, sortOrder, primary, colorValueId, file);
    }
}
