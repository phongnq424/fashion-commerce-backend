package com.fashioncommerce.fashioncommercebackend.commerce.cod;

import com.fashioncommerce.fashioncommercebackend.commerce.cod.CodPaymentDtos.*;
import com.fashioncommerce.fashioncommercebackend.commerce.cod.CodPaymentRepository.CodCollectionState;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.finance.FinancePostingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CodPaymentServiceTests {
    private final CodPaymentRepository collections = mock(CodPaymentRepository.class);
    private final FinancePostingService finance = mock(FinancePostingService.class);
    private CodPaymentService service;
    private final UUID actor = UUID.randomUUID();
    private final UUID shopId = UUID.randomUUID();
    private final UUID collectionId = UUID.randomUUID();
    private final UUID paymentId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();
    private final UUID shopOrderId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        reset(collections, finance);
        service = new CodPaymentService(collections, finance);
    }

    @Test
    void confirmsExactCodAmountOnlyAfterDelivery() {
        CodCollectionState state = state("AWAITING_COLLECTION", "COMPLETED", null, null, null);
        CodCollectionResponse response = response("COLLECTED", 230_000L, "COL-1", null);
        when(collections.forUpdate(shopId, collectionId)).thenReturn(Optional.of(state));
        when(collections.collection(shopId, collectionId)).thenReturn(Optional.of(response));
        Instant collectedAt = Instant.now().minusSeconds(30);

        assertThat(service.confirmCollected(actor, shopId, collectionId,
                new ConfirmCodCollectionRequest(230_000L, "COL-1", collectedAt, "Carrier confirmed")))
                .isSameAs(response);

        verify(collections).markCollected(state, 230_000L, "COL-1", actor,
                collectedAt, "Carrier confirmed");
    }

    @Test
    void rejectsCollectedAmountMismatch() {
        when(collections.forUpdate(shopId, collectionId)).thenReturn(Optional.of(
                state("AWAITING_COLLECTION", "COMPLETED", null, null, null)));

        assertThatThrownBy(() -> service.confirmCollected(actor, shopId, collectionId,
                new ConfirmCodCollectionRequest(200_000L, "COL-1", null, null)))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("COD_AMOUNT_MISMATCH"));
        verify(collections, never()).markCollected(any(), anyLong(), anyString(), any(), any(), any());
    }

    @Test
    void rejectsCollectionBeforeSuccessfulDelivery() {
        when(collections.forUpdate(shopId, collectionId)).thenReturn(Optional.of(
                state("AWAITING_COLLECTION", "SHIPPED", null, null, null)));

        assertThatThrownBy(() -> service.confirmCollected(actor, shopId, collectionId,
                new ConfirmCodCollectionRequest(230_000L, "COL-1", null, null)))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("COD_ORDER_NOT_DELIVERED"));
    }

    @Test
    void recordsCollectionFailureAfterDispatch() {
        CodCollectionState state = state("AWAITING_COLLECTION", "SHIPPED", null, null, null);
        when(collections.forUpdate(shopId, collectionId)).thenReturn(Optional.of(state));
        when(collections.collection(shopId, collectionId)).thenReturn(Optional.of(
                response("COLLECTION_FAILED", null, null, "Buyer refused delivery")));

        service.failCollection(actor, shopId, collectionId,
                new FailCodCollectionRequest("Buyer refused delivery", null));

        verify(collections).markFailed(eq(state), eq("Buyer refused delivery"), eq(actor), any(Instant.class));
    }

    @Test
    void reconciliationRequiresCollectedState() {
        when(collections.forUpdate(shopId, collectionId)).thenReturn(Optional.of(
                state("AWAITING_COLLECTION", "COMPLETED", null, null, null)));

        assertThatThrownBy(() -> service.reconcile(actor, shopId, collectionId,
                new ReconcileCodCollectionRequest("REC-1", null, null)))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("COD_COLLECTION_NOT_RECONCILABLE"));
    }

    @Test
    void reconciliationPostsShopSettlementInTheSameBusinessFlow() {
        CodCollectionState state = state("COLLECTED", "COMPLETED", 230_000L, "COL-1", null);
        CodCollectionResponse response = response("RECONCILED", 230_000L, "COL-1", null);
        Instant reconciledAt = Instant.now().minusSeconds(10);
        when(collections.forUpdate(shopId, collectionId)).thenReturn(Optional.of(state));
        when(collections.collection(shopId, collectionId)).thenReturn(Optional.of(response));

        assertThat(service.reconcile(actor, shopId, collectionId,
                new ReconcileCodCollectionRequest("REC-1", reconciledAt, "Matched statement")))
                .isSameAs(response);

        verify(collections).reconcile(state, "REC-1", actor, reconciledAt, "Matched statement");
        verify(finance).settleCod(shopId, shopOrderId, collectionId, actor, reconciledAt);
    }

    @Test
    void repeatedCollectionConfirmationWithSameFactsIsIdempotent() {
        CodCollectionState state = state("COLLECTED", "COMPLETED", 230_000L, "COL-1", null);
        CodCollectionResponse response = response("COLLECTED", 230_000L, "COL-1", null);
        when(collections.forUpdate(shopId, collectionId)).thenReturn(Optional.of(state));
        when(collections.collection(shopId, collectionId)).thenReturn(Optional.of(response));

        assertThat(service.confirmCollected(actor, shopId, collectionId,
                new ConfirmCodCollectionRequest(230_000L, "COL-1", null, null))).isSameAs(response);
        verify(collections, never()).markCollected(any(), anyLong(), anyString(), any(), any(), any());
    }

    private CodCollectionState state(String status, String shopOrderStatus, Long amount,
                                     String collectionReference, String reconciliationReference) {
        return new CodCollectionState(collectionId, paymentId, orderId, shopOrderId, shopId,
                status, 230_000L, amount, collectionReference, null, reconciliationReference,
                amount == null ? null : Instant.now().minusSeconds(60), null, Instant.now().minusSeconds(3600),
                0, shopOrderStatus, "AWAITING_COLLECTION");
    }

    private CodCollectionResponse response(String status, Long amount, String reference, String failure) {
        Instant now = Instant.now();
        return new CodCollectionResponse(collectionId, paymentId, orderId, "ORD-1", shopOrderId,
                "ORD-1-S01", shopId, status, 230_000L, amount, "VND",
                "COLLECTED".equals(status) ? "PAID" : "AWAITING_COLLECTION", reference,
                failure, amount == null ? null : now, amount == null ? null : actor,
                null, null, null, null, 1, now, now, List.of());
    }
}
