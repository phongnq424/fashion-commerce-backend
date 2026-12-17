package com.fashioncommerce.fashioncommercebackend.commerce.cod;

import com.fashioncommerce.fashioncommercebackend.commerce.cod.CodPaymentDtos.*;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.security.principal.CurrentIdentity;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
public class CodPaymentController {
    private final CodPaymentService shopService;
    private final CodOperationsService platformService;

    public CodPaymentController(CodPaymentService shopService, CodOperationsService platformService) {
        this.shopService = shopService;
        this.platformService = platformService;
    }

    // ---- shop: read only -------------------------------------------------------------------

    @GetMapping("/api/v1/shops/{shopId}/cod-payments")
    public SliceResponse<CodCollectionSummaryResponse> list(
            @PathVariable UUID shopId, @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "20") int limit, @RequestParam(defaultValue = "0") int offset) {
        return shopService.list(shopId, status, limit, offset);
    }

    @GetMapping("/api/v1/shops/{shopId}/cod-payments/{collectionId}")
    public CodCollectionResponse collection(@PathVariable UUID shopId, @PathVariable UUID collectionId) {
        return shopService.collection(shopId, collectionId);
    }

    // ---- platform operations and finance ---------------------------------------------------

    @GetMapping("/api/v1/admin/cod-collections")
    public SliceResponse<CodCollectionSummaryResponse> adminList(
            @RequestParam(required = false) UUID shopId, @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "20") int limit, @RequestParam(defaultValue = "0") int offset) {
        return platformService.list(shopId, status, limit, offset);
    }

    @GetMapping("/api/v1/admin/cod-collections/{collectionId}")
    public CodCollectionResponse adminCollection(@PathVariable UUID collectionId) {
        return platformService.collection(collectionId);
    }

    @PostMapping("/api/v1/admin/cod-collections/{collectionId}/collect")
    public CodCollectionResponse confirmCollected(Authentication identity, @PathVariable UUID collectionId,
                                                  @Valid @RequestBody ConfirmCodCollectionRequest request) {
        return platformService.confirmCollected(userId(identity), collectionId, request);
    }

    @PostMapping("/api/v1/admin/cod-collections/{collectionId}/fail")
    public CodCollectionResponse failCollection(Authentication identity, @PathVariable UUID collectionId,
                                                @Valid @RequestBody FailCodCollectionRequest request) {
        return platformService.failCollection(userId(identity), collectionId, request);
    }

    @PostMapping("/api/v1/admin/cod-collections/{collectionId}/reconcile")
    public CodCollectionResponse reconcile(Authentication identity, @PathVariable UUID collectionId,
                                           @Valid @RequestBody ReconcileCodCollectionRequest request) {
        return platformService.reconcile(userId(identity), collectionId, request);
    }

    private static UUID userId(Authentication identity) {
        return CurrentIdentity.userId(identity).orElseThrow();
    }
}
