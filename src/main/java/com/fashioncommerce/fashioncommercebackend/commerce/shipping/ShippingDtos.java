package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ShippingDtos {
    private ShippingDtos() { }

    public record ParcelRequest(
            @NotBlank @Size(max = 60) @Pattern(regexp = "[A-Za-z0-9._-]+") String carrierCode,
            @NotBlank @Pattern(regexp = "MOCK|MANUAL|GHN_STAGING") String mode,
            @Min(1) @Max(50000) int weightGram,
            @Min(1) @Max(200) int lengthCm,
            @Min(1) @Max(200) int widthCm,
            @Min(1) @Max(200) int heightCm,
            @Positive Integer ghnToDistrictId,
            @Size(max = 20) @Pattern(regexp = "[0-9A-Za-z]*") String ghnToWardCode,
            @Positive Integer ghnToWardIdV2,
            @Size(max = 120) String trackingNumber) { }

    public record DisputeRequest(@NotBlank @Size(max = 500) String reason) { }

    public record ResolveDisputeRequest(@NotBlank @Size(max = 500) String resolutionNote) { }

    public record SimulateEventRequest(
            @NotBlank @Size(max = 40) String providerStatus,
            @Size(max = 120) String externalEventId,
            @Size(max = 200) String location,
            @Size(max = 500) String description) { }

    public record ShippingModeResponse(String mode, boolean available, boolean sandbox, String description) { }

    public record ShipmentStateResponse(
            UUID shipmentId, UUID shopOrderId, String status, String providerMode, String requestState,
            String trackingNumber, String lastProviderStatus, String lastProviderError,
            int bookingAttempt, Long providerFeeMinor, boolean sandbox, ParcelRequest parcel) { }

    public record AdminShipmentSummary(
            UUID id, UUID shopOrderId, String shopOrderNumber, UUID shopId, String shopName,
            String shopOrderStatus, String paymentMethod, String carrierCode, String providerMode,
            String requestState, String status, String trackingNumber, String lastProviderStatus,
            String lastProviderError, Long providerFeeMinor, String codStatus, int openDisputes,
            Instant deliveredAt, Instant updatedAt) { }

    public record ShippingEventInboxResponse(
            UUID id, String source, String externalKey, String providerStatus, String outcome,
            Instant occurredAt, Instant receivedAt, Instant processedAt) { }

    public record AdminShipmentDetail(
            AdminShipmentSummary shipment,
            List<com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.ShipmentEventResponse> events,
            List<ShippingEventInboxResponse> inbox,
            List<DisputeResponse> disputes) { }

    public record DisputeResponse(
            UUID id, UUID shipmentId, UUID shopOrderId, String shopOrderNumber, UUID shopId,
            UUID reportedBy, String reason, String status, String resolutionNote, UUID resolvedBy,
            Instant createdAt, Instant resolvedAt) { }
}
