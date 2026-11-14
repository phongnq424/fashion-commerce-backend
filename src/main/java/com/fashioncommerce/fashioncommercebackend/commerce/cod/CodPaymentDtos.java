package com.fashioncommerce.fashioncommercebackend.commerce.cod;

import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class CodPaymentDtos {
    private CodPaymentDtos() { }

    public enum CodCollectionStatus {
        AWAITING_COLLECTION, COLLECTION_FAILED, COLLECTED, RECONCILED, CANCELLED
    }

    public record ConfirmCodCollectionRequest(
            @NotNull @PositiveOrZero Long amountCollectedMinor,
            @NotBlank @Size(max = 160) String collectionReference,
            Instant collectedAt,
            @Size(max = 500) String note) { }

    public record FailCodCollectionRequest(
            @NotBlank @Size(max = 500) String reason,
            Instant occurredAt) { }

    public record ReconcileCodCollectionRequest(
            @NotBlank @Size(max = 160) String reconciliationReference,
            Instant reconciledAt,
            @Size(max = 500) String note) { }

    public record CodCollectionEventResponse(
            UUID id, String fromStatus, String toStatus, UUID actorUserId,
            Long amountMinor, String reference, String reason,
            Instant occurredAt, Instant createdAt) { }

    public record CodCollectionResponse(
            UUID id, UUID paymentId, UUID orderId, String orderNumber,
            UUID shopOrderId, String shopOrderNumber, UUID shopId,
            String status, long expectedAmountMinor, Long collectedAmountMinor,
            String currency, String paymentStatus, String collectionReference,
            String failureReason, Instant collectedAt, UUID collectedBy,
            Instant reconciledAt, UUID reconciledBy, String reconciliationReference,
            String reconciliationNote, long version, Instant createdAt, Instant updatedAt,
            List<CodCollectionEventResponse> events) { }

    public record CodCollectionSummaryResponse(
            UUID id, UUID paymentId, UUID orderId, String orderNumber,
            UUID shopOrderId, String shopOrderNumber, String shopOrderStatus,
            String status, long expectedAmountMinor, Long collectedAmountMinor,
            String currency, String paymentStatus, Instant collectedAt,
            Instant reconciledAt, Instant updatedAt) { }
}
