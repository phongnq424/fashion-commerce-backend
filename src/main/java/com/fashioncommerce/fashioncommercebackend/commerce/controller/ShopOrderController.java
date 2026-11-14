package com.fashioncommerce.fashioncommercebackend.commerce.controller;

import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.*;
import com.fashioncommerce.fashioncommercebackend.commerce.service.ShopOrderService;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.security.principal.CurrentIdentity;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/shops/{shopId}/orders")
public class ShopOrderController {
    private final ShopOrderService service;

    public ShopOrderController(ShopOrderService service) {
        this.service = service;
    }

    @GetMapping
    public SliceResponse<ShopOrderSummaryResponse> list(
            Authentication identity, @PathVariable UUID shopId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return service.list(shopId, status, limit, offset);
    }

    @GetMapping("/{shopOrderId}")
    public ShopOrderDetailResponse detail(Authentication identity, @PathVariable UUID shopId,
                                          @PathVariable UUID shopOrderId) {
        return service.detail(shopId, shopOrderId);
    }

    @PostMapping("/{shopOrderId}/confirm")
    public ShopOrderDetailResponse confirm(Authentication identity, @PathVariable UUID shopId,
                                           @PathVariable UUID shopOrderId,
                                           @Valid @RequestBody(required = false) ConfirmShopOrderRequest request) {
        return service.confirm(userId(identity), shopId, shopOrderId, request);
    }

    @PostMapping("/{shopOrderId}/ready-to-ship")
    public ShopOrderDetailResponse readyToShip(Authentication identity, @PathVariable UUID shopId,
                                               @PathVariable UUID shopOrderId) {
        return service.readyToShip(userId(identity), shopId, shopOrderId);
    }

    @PostMapping("/{shopOrderId}/cancel")
    public ShopOrderDetailResponse cancel(Authentication identity, @PathVariable UUID shopId,
                                          @PathVariable UUID shopOrderId,
                                          @Valid @RequestBody CancelShopOrderRequest request) {
        return service.cancel(userId(identity), shopId, shopOrderId, request);
    }

    @PostMapping("/{shopOrderId}/dispatch")
    public ShopOrderDetailResponse dispatch(Authentication identity, @PathVariable UUID shopId,
                                            @PathVariable UUID shopOrderId,
                                            @Valid @RequestBody DispatchShopOrderRequest request) {
        return service.dispatch(userId(identity), shopId, shopOrderId, request);
    }

    @PostMapping("/{shopOrderId}/shipment-status")
    public ShopOrderDetailResponse updateShipmentStatus(
            Authentication identity, @PathVariable UUID shopId, @PathVariable UUID shopOrderId,
            @Valid @RequestBody UpdateShipmentStatusRequest request) {
        return service.updateShipmentStatus(userId(identity), shopId, shopOrderId, request);
    }

    private static UUID userId(Authentication identity) {
        return CurrentIdentity.userId(identity).orElseThrow();
    }
}
