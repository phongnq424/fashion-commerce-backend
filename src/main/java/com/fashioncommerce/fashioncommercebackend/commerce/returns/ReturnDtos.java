package com.fashioncommerce.fashioncommercebackend.commerce.returns;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ReturnDtos {
    private ReturnDtos() {
    }

    public record ReturnItemRequest(
            @NotNull UUID orderItemId,
            @Min(1) int quantity) {
    }

    public record CreateReturnRequest(
            @NotNull UUID shopOrderId,
            @NotBlank @Size(max = 40) @Pattern(regexp = "[A-Z0-9_]+") String reasonCode,
            @Size(max = 5000) String description,
            @Size(max = 8) List<@NotBlank @Size(max = 500) String> evidenceKeys,
            @NotEmpty @Size(max = 100) List<@Valid ReturnItemRequest> items) {
    }

    public enum ReturnDecision {
        APPROVE,
        REJECT
    }

    public record DecideReturnRequest(
            @NotNull ReturnDecision decision,
            @Size(max = 500) String note) {
    }

    public record DispatchReturnRequest(
            @NotBlank @Size(max = 60) String carrierCode,
            @NotBlank @Size(max = 120) String trackingNumber,
            Instant shippedAt) {
    }

    public record ReceiveReturnRequest(
            Instant receivedAt,
            @Size(max = 500) String note) {
    }

    public record ManualCodRefundRequest(
            @NotNull @Positive Long amountMinor,
            @NotBlank @Size(max = 160) String reference,
            Instant processedAt,
            @Size(max = 500) String note) {
    }

    public record ReturnItemResponse(
            UUID orderItemId,
            UUID productId,
            UUID variantId,
            String productName,
            String sellerSku,
            int purchasedQuantity,
            int returnQuantity,
            long requestedRefundMinor) {
    }

    public record ReturnEventResponse(
            UUID id,
            String fromStatus,
            String toStatus,
            UUID actorUserId,
            String note,
            Instant occurredAt) {
    }

    /** bankCode / bankName / accountNumber / accountHolder: tài khoản người mua đã nhận tiền (hoàn tiền tay COD). */
    public record RefundResponse(
            UUID id,
            String refundNumber,
            long amountMinor,
            String method,
            String status,
            String reference,
            UUID processedBy,
            Instant processedAt,
            String bankCode,
            String bankName,
            String accountNumber,
            String accountHolder) {
        public RefundResponse(UUID id, String refundNumber, long amountMinor, String method, String status,
                              String reference, UUID processedBy, Instant processedAt) {
            this(id, refundNumber, amountMinor, method, status, reference, processedBy, processedAt,
                    null, null, null, null);
        }
    }

    public record ReturnResponse(
            UUID id,
            UUID orderId,
            UUID shopOrderId,
            String shopOrderNumber,
            UUID shopId,
            UUID buyerId,
            String reasonCode,
            String description,
            List<String> evidenceKeys,
            String status,
            String decisionNote,
            Instant createdAt,
            Instant dispatchedAt,
            Instant receivedAt,
            String carrierCode,
            String trackingNumber,
            List<ReturnItemResponse> items,
            long requestedRefundMinor,
            RefundResponse refund,
            List<ReturnEventResponse> events, String paymentMethod, String codStatus, String buyerName) {
        public ReturnResponse(UUID id, UUID orderId, UUID shopOrderId, String shopOrderNumber,
                              UUID shopId, UUID buyerId, String reasonCode, String description,
                              List<String> evidenceKeys, String status, String decisionNote,
                              Instant createdAt, Instant dispatchedAt, Instant receivedAt,
                              String carrierCode, String trackingNumber, List<ReturnItemResponse> items,
                              long requestedRefundMinor, RefundResponse refund, List<ReturnEventResponse> events) {
            this(id, orderId, shopOrderId, shopOrderNumber, shopId, buyerId, reasonCode, description,
                    evidenceKeys, status, decisionNote, createdAt, dispatchedAt, receivedAt,
                    carrierCode, trackingNumber, items, requestedRefundMinor, refund, events, null, null, null);
        }
    }

    public record ReturnSummaryResponse(
            UUID id,
            UUID orderId,
            UUID shopOrderId,
            String shopOrderNumber,
            String status,
            String reasonCode,
            long requestedRefundMinor,
            Instant createdAt,
            Instant updatedAt) {
    }
}
