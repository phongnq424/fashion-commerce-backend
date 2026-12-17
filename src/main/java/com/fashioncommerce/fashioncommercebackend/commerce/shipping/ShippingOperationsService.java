package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingDtos.*;
import com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingEventService.CarrierEvent;
import com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingEventService.Outcome;
import com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingRepository.ShipmentRecord;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/** Platform operations: observe shipments, simulate sandbox carrier events, resolve shop discrepancy reports. */
@Service
public class ShippingOperationsService {
    private static final Set<String> STATUSES = Set.of("REQUESTED", "CREATED", "PICKED_UP", "IN_TRANSIT",
            "OUT_FOR_DELIVERY", "DELIVERED", "DELIVERY_FAILED", "RETURNING", "RETURNED", "CANCELLED", "EXCEPTION");
    private static final Set<String> MODES = Set.of("MOCK", "MANUAL", "GHN_STAGING");

    private final ShippingRepository shipments;
    private final ShippingEventService events;
    private final GhnStagingProvider ghn;

    public ShippingOperationsService(ShippingRepository shipments, ShippingEventService events, GhnStagingProvider ghn) {
        this.shipments = shipments;
        this.events = events;
        this.ghn = ghn;
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.shipping.operate')")
    public SliceResponse<AdminShipmentSummary> list(String status, String mode, String query, int limit, int offset) {
        page(limit, offset);
        String s = upper(status, STATUSES, "SHIPMENT_STATUS_INVALID");
        String m = upper(mode, MODES, "SHIPPING_MODE_INVALID");
        String q = query == null || query.isBlank() ? null : query.strip();
        List<AdminShipmentSummary> rows = shipments.adminShipments(s, m, q, limit + 1, offset);
        boolean more = rows.size() > limit;
        return new SliceResponse<>(more ? rows.subList(0, limit) : rows, limit, offset, more);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.shipping.operate')")
    public AdminShipmentDetail detail(UUID shipmentId) {
        AdminShipmentSummary summary = shipments.adminShipment(shipmentId).orElseThrow(ShippingOperationsService::notFound);
        return new AdminShipmentDetail(summary, shipments.events(shipmentId), shipments.inbox(shipmentId),
                shipments.disputesForShipment(shipmentId));
    }

    /** Only sandbox mock events and operations-recorded manual events may be injected by people. */
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.shipping.operate')")
    public AdminShipmentDetail simulate(UUID actor, UUID shipmentId, SimulateEventRequest request) {
        ShipmentRecord shipment = shipments.byId(shipmentId, false).orElseThrow(ShippingOperationsService::notFound);
        if (!Set.of("MOCK", "MANUAL").contains(shipment.mode())) throw new ApiException(HttpStatus.CONFLICT,
                "SHIPPING_SIMULATION_FORBIDDEN", "GHN Staging states come only from GHN (webhook or sync)");
        if (ShippingStatus.normalize(request.providerStatus()) == null) throw new ApiException(HttpStatus.BAD_REQUEST,
                "SHIPMENT_STATUS_INVALID", "Unknown carrier status");
        String key = request.externalEventId() == null || request.externalEventId().isBlank()
                ? UUID.randomUUID().toString() : request.externalEventId().strip();
        Outcome outcome = events.apply(new CarrierEvent(shipmentId, shipment.mode() + "_SIMULATOR", key,
                request.providerStatus().strip(), Instant.now(), actor, request.location(), request.description()));
        if (outcome == Outcome.IGNORED) throw new ApiException(HttpStatus.CONFLICT, "SHIPMENT_TRANSITION_INVALID",
                "Shipment cannot move from " + shipment.status() + " to " + request.providerStatus());
        return detail(shipmentId);
    }

    /** Pulls the current GHN Staging status now instead of waiting for the poller. */
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.shipping.operate')")
    public AdminShipmentDetail syncGhn(UUID shipmentId) {
        ShipmentRecord shipment = shipments.byId(shipmentId, false).orElseThrow(ShippingOperationsService::notFound);
        if (!"GHN_STAGING".equals(shipment.mode()) || shipment.trackingNumber() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "SHIPMENT_NOT_GHN", "Only confirmed GHN Staging shipments sync");
        }
        try {
            ShippingProvider.Tracking tracking = ghn.track(shipment.trackingNumber());
            events.apply(GhnStagingPolling.event(shipmentId, shipment.trackingNumber(), tracking));
        } catch (ShippingProviderException ex) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, ex.getMessage(), "GHN Staging status could not be read");
        }
        return detail(shipmentId);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.shipping.operate')")
    public List<DisputeResponse> disputes(String status, int limit, int offset) {
        page(limit, offset);
        return shipments.disputes(null, upper(status, Set.of("OPEN", "RESOLVED"), "DISPUTE_STATUS_INVALID"),
                limit, offset);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.shipping.operate')")
    public DisputeResponse resolveDispute(UUID actor, UUID disputeId, ResolveDisputeRequest request) {
        DisputeResponse dispute = shipments.dispute(disputeId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "DISPUTE_NOT_FOUND", "Dispute not found"));
        if ("RESOLVED".equals(dispute.status())) return dispute;
        shipments.resolveDispute(disputeId, actor, request.resolutionNote().strip());
        return shipments.dispute(disputeId).orElseThrow();
    }

    private static String upper(String value, Set<String> allowed, String code) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.strip().toUpperCase(Locale.ROOT);
        if (!allowed.contains(normalized)) throw new ApiException(HttpStatus.BAD_REQUEST, code, "Unsupported filter");
        return normalized;
    }

    private static void page(int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) throw new ApiException(HttpStatus.BAD_REQUEST,
                "PAGINATION_INVALID", "Limit must be 1-100 and offset must be non-negative");
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "SHIPMENT_NOT_FOUND", "Shipment not found");
    }
}
