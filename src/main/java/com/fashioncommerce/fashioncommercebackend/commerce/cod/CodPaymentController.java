package com.fashioncommerce.fashioncommercebackend.commerce.cod;

import com.fashioncommerce.fashioncommercebackend.commerce.cod.CodPaymentDtos.*;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.security.principal.CurrentIdentity;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/shops/{shopId}/cod-payments")
public class CodPaymentController {
    private final CodPaymentService service;

    public CodPaymentController(CodPaymentService service) {
        this.service = service;
    }

    @GetMapping
    public SliceResponse<CodCollectionSummaryResponse> list(
            Authentication identity, @PathVariable UUID shopId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return service.list(shopId, status, limit, offset);
    }

    @GetMapping("/{collectionId}")
    public CodCollectionResponse collection(Authentication identity, @PathVariable UUID shopId,
                                            @PathVariable UUID collectionId) {
        return service.collection(shopId, collectionId);
    }

    @PostMapping("/{collectionId}/collect")
    public CodCollectionResponse confirmCollected(
            Authentication identity, @PathVariable UUID shopId, @PathVariable UUID collectionId,
            @Valid @RequestBody ConfirmCodCollectionRequest request) {
        return service.confirmCollected(userId(identity), shopId, collectionId, request);
    }

    @PostMapping("/{collectionId}/fail")
    public CodCollectionResponse failCollection(
            Authentication identity, @PathVariable UUID shopId, @PathVariable UUID collectionId,
            @Valid @RequestBody FailCodCollectionRequest request) {
        return service.failCollection(userId(identity), shopId, collectionId, request);
    }

    @PostMapping("/{collectionId}/reconcile")
    public CodCollectionResponse reconcile(
            Authentication identity, @PathVariable UUID shopId, @PathVariable UUID collectionId,
            @Valid @RequestBody ReconcileCodCollectionRequest request) {
        return service.reconcile(userId(identity), shopId, collectionId, request);
    }

    private static UUID userId(Authentication identity) {
        return CurrentIdentity.userId(identity).orElseThrow();
    }
}
