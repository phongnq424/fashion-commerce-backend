package com.fashioncommerce.fashioncommercebackend.commerce.cod;

import com.fashioncommerce.fashioncommercebackend.commerce.cod.CodPaymentDtos.*;
import com.fashioncommerce.fashioncommercebackend.commerce.cod.CodPaymentRepository.CodCollectionState;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * Platform-side COD lifecycle, separated by duty:
 * <ul>
 *   <li>carrier events (system): delivered parcel means the carrier collected the cash; returned parcel means it did not;</li>
 *   <li>platform operations ({@code platform.cod.collect}): record or correct collection evidence;</li>
 *   <li>platform finance ({@code platform.cod.reconcile}): confirm the carrier remitted the cash.</li>
 * </ul>
 * Reconciliation does not credit the seller. Settlement is released later, once, by the system.
 */
@Service
public class CodOperationsService {
    private static final Set<String> DELIVERED_ORDER = Set.of("DELIVERED", "COMPLETED");
    private final CodPaymentRepository collections;

    public CodOperationsService(CodPaymentRepository collections) {
        this.collections = collections;
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.cod.collect') "
            + "or @platformAuthorization.hasPermission(authentication, 'platform.cod.reconcile')")
    public SliceResponse<CodCollectionSummaryResponse> list(UUID shopId, String status, int limit, int offset) {
        CodPaymentService.validatePage(limit, offset);
        List<CodCollectionSummaryResponse> rows = collections.summaries(shopId,
                CodPaymentService.normalizeStatus(status), limit + 1, offset);
        boolean hasMore = rows.size() > limit;
        return new SliceResponse<>(hasMore ? rows.subList(0, limit) : rows, limit, offset, hasMore);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.cod.collect') "
            + "or @platformAuthorization.hasPermission(authentication, 'platform.cod.reconcile')")
    public CodCollectionResponse collection(UUID collectionId) {
        return required(collectionId);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.cod.collect')")
    public CodCollectionResponse confirmCollected(UUID actor, UUID collectionId, ConfirmCodCollectionRequest request) {
        CodCollectionState state = lock(collectionId);
        String reference = request.collectionReference().strip();
        long amount = request.amountCollectedMinor();
        if (Set.of("COLLECTED", "RECONCILED").contains(state.status())) {
            if (Objects.equals(state.collectedAmountMinor(), amount) && reference.equals(state.collectionReference())) {
                return required(collectionId);
            }
            throw conflict("COD_COLLECTION_ALREADY_CONFIRMED", "COD collection was already confirmed differently");
        }
        requireStatus(state, Set.of("AWAITING_COLLECTION", "COLLECTION_FAILED"), "COD_COLLECTION_NOT_COLLECTABLE");
        if (!DELIVERED_ORDER.contains(state.shopOrderStatus())) {
            throw conflict("COD_ORDER_NOT_DELIVERED", "COD can only be collected after carrier-verified delivery");
        }
        if (amount != state.expectedAmountMinor()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "COD_AMOUNT_MISMATCH",
                    "Collected amount must equal the shop order COD amount");
        }
        Instant at = eventTime(request.collectedAt(), state.createdAt(), "COD_COLLECTION_TIME_INVALID");
        collections.markCollected(state, amount, reference, actor, at, request.note());
        return required(collectionId);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.cod.collect')")
    public CodCollectionResponse failCollection(UUID actor, UUID collectionId, FailCodCollectionRequest request) {
        CodCollectionState state = lock(collectionId);
        String reason = request.reason().strip();
        if ("COLLECTION_FAILED".equals(state.status()) && reason.equals(state.failureReason())) {
            return required(collectionId);
        }
        requireStatus(state, Set.of("AWAITING_COLLECTION"), "COD_COLLECTION_NOT_FAILABLE");
        if (!Set.of("SHIPPED", "DELIVERED", "COMPLETED").contains(state.shopOrderStatus())) {
            throw conflict("COD_ORDER_NOT_DISPATCHED", "COD failure can only be recorded after carrier pickup");
        }
        Instant at = eventTime(request.occurredAt(), state.createdAt(), "COD_COLLECTION_TIME_INVALID");
        collections.markFailed(state, reason, actor, at);
        return required(collectionId);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.cod.reconcile')")
    public CodCollectionResponse reconcile(UUID actor, UUID collectionId, ReconcileCodCollectionRequest request) {
        CodCollectionState state = lock(collectionId);
        String reference = request.reconciliationReference().strip();
        if ("RECONCILED".equals(state.status())) {
            if (reference.equals(state.reconciliationReference())) return required(collectionId);
            throw conflict("COD_COLLECTION_ALREADY_RECONCILED",
                    "COD collection was already reconciled with a different reference");
        }
        requireStatus(state, Set.of("COLLECTED"), "COD_COLLECTION_NOT_RECONCILABLE");
        Instant at = eventTime(request.reconciledAt(), state.collectedAt(), "COD_RECONCILIATION_TIME_INVALID");
        collections.reconcile(state, reference, actor, at, request.note());
        return required(collectionId);
    }

    /**
     * System: the carrier reported a COD parcel as delivered, so the carrier holds the cash.
     * A simulated carrier (MOCK, GHN_STAGING) moves no real money and sends no remittance statement,
     * so the system also records the remittance (RECONCILED, no actor) — nobody has anything to reconcile.
     * A real carrier (MANUAL) stays COLLECTED until platform finance reconciles it.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void collectedByCarrier(UUID shopOrderId, String reference, Instant occurredAt, boolean simulatedCarrier) {
        collections.forUpdateByShopOrder(shopOrderId).ifPresent(state -> {
            if (!Set.of("AWAITING_COLLECTION", "COLLECTION_FAILED").contains(state.status())) return;
            Instant at = occurredAt.isBefore(state.createdAt()) ? state.createdAt() : occurredAt;
            collections.markCollected(state, state.expectedAmountMinor(), reference, null, at,
                    "Carrier delivery event");
            if (!simulatedCarrier) return;
            collections.forUpdate(state.id()).ifPresent(collected -> collections.reconcile(collected,
                    "SIMULATED-REMITTANCE:" + reference, null, at, "Simulated carrier remittance"));
        });
    }

    /** System: the carrier returned the parcel, so nothing was collected. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void failedByCarrier(UUID shopOrderId, String reason, Instant occurredAt) {
        collections.forUpdateByShopOrder(shopOrderId).ifPresent(state -> {
            if (!"AWAITING_COLLECTION".equals(state.status())) return;
            Instant at = occurredAt.isBefore(state.createdAt()) ? state.createdAt() : occurredAt;
            collections.markFailed(state, reason, null, at);
        });
    }

    private CodCollectionState lock(UUID collectionId) {
        return collections.forUpdate(collectionId).orElseThrow(CodPaymentService::notFound);
    }

    private CodCollectionResponse required(UUID collectionId) {
        return collections.collection(collectionId).orElseThrow(CodPaymentService::notFound);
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
            throw new ApiException(HttpStatus.BAD_REQUEST, code, "Event time is outside the valid COD lifecycle window");
        }
        return value;
    }

    private static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}
