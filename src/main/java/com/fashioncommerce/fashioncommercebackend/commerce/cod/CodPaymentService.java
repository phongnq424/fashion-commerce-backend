package com.fashioncommerce.fashioncommercebackend.commerce.cod;

import com.fashioncommerce.fashioncommercebackend.commerce.cod.CodPaymentDtos.*;
import com.fashioncommerce.fashioncommercebackend.commerce.cod.CodPaymentRepository.CodCollectionState;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.finance.FinancePostingService;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Service
public class CodPaymentService {
    private static final Set<String> STATUSES = Arrays.stream(CodCollectionStatus.values())
            .map(Enum::name).collect(java.util.stream.Collectors.toUnmodifiableSet());
    private final CodPaymentRepository collections;
    private final FinancePostingService finance;

    public CodPaymentService(CodPaymentRepository collections, FinancePostingService finance) {
        this.collections = collections; this.finance = finance;
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.cod.manage')")
    public SliceResponse<CodCollectionSummaryResponse> list(
            UUID shopId, String status, int limit, int offset) {
        validatePage(limit, offset);
        String normalized = normalizeStatus(status);
        List<CodCollectionSummaryResponse> rows = collections.summaries(shopId, normalized, limit + 1, offset);
        boolean hasMore = rows.size() > limit;
        return new SliceResponse<>(hasMore ? rows.subList(0, limit) : rows, limit, offset, hasMore);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.cod.manage')")
    public CodCollectionResponse collection(UUID shopId, UUID collectionId) {
        return required(shopId, collectionId);
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.cod.manage')")
    public CodCollectionResponse confirmCollected(UUID actor, UUID shopId, UUID collectionId,
                                                  ConfirmCodCollectionRequest request) {
        CodCollectionState state = requiredForUpdate(shopId, collectionId);
        String reference = request.collectionReference().strip();
        long amount = request.amountCollectedMinor();
        if (Set.of("COLLECTED", "RECONCILED").contains(state.status())) {
            if (Objects.equals(state.collectedAmountMinor(), amount)
                    && reference.equals(state.collectionReference())) return required(shopId, collectionId);
            throw conflict("COD_COLLECTION_ALREADY_CONFIRMED", "COD collection was already confirmed differently");
        }
        requireStatus(state, Set.of("AWAITING_COLLECTION", "COLLECTION_FAILED"),
                "COD_COLLECTION_NOT_COLLECTABLE");
        if (!"COMPLETED".equals(state.shopOrderStatus())) {
            throw conflict("COD_ORDER_NOT_DELIVERED", "COD can only be collected after successful delivery");
        }
        if (amount != state.expectedAmountMinor()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "COD_AMOUNT_MISMATCH",
                    "Collected amount must equal the shop order COD amount");
        }
        Instant occurredAt = eventTime(request.collectedAt(), state.createdAt(), "COD_COLLECTION_TIME_INVALID");
        collections.markCollected(state, amount, reference, actor, occurredAt, request.note());
        return required(shopId, collectionId);
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.cod.manage')")
    public CodCollectionResponse failCollection(UUID actor, UUID shopId, UUID collectionId,
                                                FailCodCollectionRequest request) {
        CodCollectionState state = requiredForUpdate(shopId, collectionId);
        String reason = request.reason().strip();
        if ("COLLECTION_FAILED".equals(state.status()) && reason.equals(state.failureReason())) {
            return required(shopId, collectionId);
        }
        requireStatus(state, Set.of("AWAITING_COLLECTION"), "COD_COLLECTION_NOT_FAILABLE");
        if (!Set.of("SHIPPED", "COMPLETED").contains(state.shopOrderStatus())) {
            throw conflict("COD_ORDER_NOT_DISPATCHED", "COD failure can only be recorded after dispatch");
        }
        Instant occurredAt = eventTime(request.occurredAt(), state.createdAt(), "COD_COLLECTION_TIME_INVALID");
        collections.markFailed(state, reason, actor, occurredAt);
        return required(shopId, collectionId);
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.cod.manage')")
    public CodCollectionResponse reconcile(UUID actor, UUID shopId, UUID collectionId,
                                           ReconcileCodCollectionRequest request) {
        CodCollectionState state = requiredForUpdate(shopId, collectionId);
        String reference = request.reconciliationReference().strip();
        if ("RECONCILED".equals(state.status())) {
            if (reference.equals(state.reconciliationReference())) {
                finance.settleCod(shopId, state.shopOrderId(), state.id(), actor,
                        state.reconciledAt() == null ? Instant.now() : state.reconciledAt());
                return required(shopId, collectionId);
            }
            throw conflict("COD_COLLECTION_ALREADY_RECONCILED",
                    "COD collection was already reconciled with a different reference");
        }
        requireStatus(state, Set.of("COLLECTED"), "COD_COLLECTION_NOT_RECONCILABLE");
        Instant occurredAt = eventTime(request.reconciledAt(), state.collectedAt(),
                "COD_RECONCILIATION_TIME_INVALID");
        collections.reconcile(state, reference, actor, occurredAt, request.note());
        finance.settleCod(shopId, state.shopOrderId(), state.id(), actor, occurredAt);
        return required(shopId, collectionId);
    }

    private CodCollectionState requiredForUpdate(UUID shopId, UUID collectionId) {
        return collections.forUpdate(shopId, collectionId).orElseThrow(CodPaymentService::notFound);
    }

    private CodCollectionResponse required(UUID shopId, UUID collectionId) {
        return collections.collection(shopId, collectionId).orElseThrow(CodPaymentService::notFound);
    }

    private static void requireStatus(CodCollectionState state, Set<String> allowed, String code) {
        if (!allowed.contains(state.status())) {
            throw conflict(code, "COD collection cannot be changed from status " + state.status());
        }
    }

    private static Instant eventTime(Instant requested, Instant earliest, String code) {
        Instant now = Instant.now();
        Instant value = requested == null ? now : requested;
        if (value.isAfter(now.plusSeconds(300)) || earliest != null && value.isBefore(earliest)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, code,
                    "Event time is outside the valid COD lifecycle window");
        }
        return value;
    }

    private static String normalizeStatus(String value) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.strip().toUpperCase(Locale.ROOT);
        if (!STATUSES.contains(normalized)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "COD_STATUS_INVALID", "Unsupported COD status");
        }
        return normalized;
    }

    private static void validatePage(int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PAGINATION_INVALID",
                    "Limit must be 1-100 and offset must be non-negative");
        }
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "COD_COLLECTION_NOT_FOUND", "COD collection not found");
    }

    private static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}
