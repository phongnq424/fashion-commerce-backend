package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.ShopOrderDetailResponse;
import com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingDtos.*;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.security.principal.CurrentIdentity;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
public class ShippingController {
    private final ShippingBookingService bookings;
    private final ShippingOperationsService operations;

    public ShippingController(ShippingBookingService bookings, ShippingOperationsService operations) {
        this.bookings = bookings;
        this.operations = operations;
    }

    // ---- shop ------------------------------------------------------------------------------

    @GetMapping("/api/v1/shipping/modes")
    public List<ShippingModeResponse> modes() { return bookings.modes(); }

    @PostMapping("/api/v1/shops/{shopId}/orders/{shopOrderId}/shipping-quote")
    public ShippingProvider.Quote quote(@PathVariable UUID shopId, @PathVariable UUID shopOrderId,
                                        @Valid @RequestBody ParcelRequest request) {
        return bookings.quote(shopId, shopOrderId, request);
    }

    @PostMapping("/api/v1/shops/{shopId}/orders/{shopOrderId}/shipping-request")
    public ShopOrderDetailResponse request(@PathVariable UUID shopId, @PathVariable UUID shopOrderId,
                                           @Valid @RequestBody ParcelRequest request) {
        return bookings.request(shopId, shopOrderId, request);
    }

    @GetMapping("/api/v1/shops/{shopId}/orders/{shopOrderId}/shipping-state")
    public ShipmentStateResponse state(@PathVariable UUID shopId, @PathVariable UUID shopOrderId) {
        return bookings.state(shopId, shopOrderId);
    }

    @PostMapping("/api/v1/shops/{shopId}/orders/{shopOrderId}/shipping-dispute")
    public DisputeResponse dispute(Authentication authentication, @PathVariable UUID shopId,
                                   @PathVariable UUID shopOrderId, @Valid @RequestBody DisputeRequest request) {
        return bookings.reportDispute(userId(authentication), shopId, shopOrderId, request);
    }

    @GetMapping("/api/v1/shops/{shopId}/shipping-disputes")
    public List<DisputeResponse> shopDisputes(@PathVariable UUID shopId,
                                              @RequestParam(defaultValue = "20") int limit,
                                              @RequestParam(defaultValue = "0") int offset) {
        return bookings.disputes(shopId, limit, offset);
    }

    // ---- platform operations ---------------------------------------------------------------

    @GetMapping("/api/v1/admin/shipping/shipments")
    public SliceResponse<AdminShipmentSummary> shipments(@RequestParam(required = false) String status,
                                                         @RequestParam(required = false) String mode,
                                                         @RequestParam(required = false) String q,
                                                         @RequestParam(defaultValue = "20") int limit,
                                                         @RequestParam(defaultValue = "0") int offset) {
        return operations.list(status, mode, q, limit, offset);
    }

    @GetMapping("/api/v1/admin/shipping/shipments/{shipmentId}")
    public AdminShipmentDetail shipment(@PathVariable UUID shipmentId) {
        return operations.detail(shipmentId);
    }

    @PostMapping("/api/v1/admin/shipping/shipments/{shipmentId}/simulate")
    public AdminShipmentDetail simulate(Authentication authentication, @PathVariable UUID shipmentId,
                                        @Valid @RequestBody SimulateEventRequest request) {
        return operations.simulate(userId(authentication), shipmentId, request);
    }

    @PostMapping("/api/v1/admin/shipping/shipments/{shipmentId}/sync")
    public AdminShipmentDetail sync(@PathVariable UUID shipmentId) {
        return operations.syncGhn(shipmentId);
    }

    @GetMapping("/api/v1/admin/shipping/disputes")
    public List<DisputeResponse> disputes(@RequestParam(required = false) String status,
                                          @RequestParam(defaultValue = "20") int limit,
                                          @RequestParam(defaultValue = "0") int offset) {
        return operations.disputes(status, limit, offset);
    }

    @PostMapping("/api/v1/admin/shipping/disputes/{disputeId}/resolve")
    public DisputeResponse resolve(Authentication authentication, @PathVariable UUID disputeId,
                                   @Valid @RequestBody ResolveDisputeRequest request) {
        return operations.resolveDispute(userId(authentication), disputeId, request);
    }

    private static UUID userId(Authentication authentication) {
        return CurrentIdentity.userId(authentication).orElseThrow();
    }
}
