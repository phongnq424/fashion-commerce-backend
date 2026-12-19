package com.fashioncommerce.fashioncommercebackend.commerce.cod;

import com.fashioncommerce.fashioncommercebackend.commerce.cod.CodPaymentDtos.*;
import com.fashioncommerce.fashioncommercebackend.commerce.cod.CodPaymentRepository.CodCollectionState;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CodOperationsServiceTests {
    private final CodPaymentRepository collections = mock(CodPaymentRepository.class);
    private CodOperationsService service;
    private final UUID actor = UUID.randomUUID();
    private final UUID shopId = UUID.randomUUID();
    private final UUID collectionId = UUID.randomUUID();
    private final UUID paymentId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();
    private final UUID shopOrderId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        reset(collections);
        service = new CodOperationsService(collections);
    }

    @Test
    void operationsConfirmExactCodAmountAfterCarrierDelivery() {
        CodCollectionState state = state("AWAITING_COLLECTION", "DELIVERED", null, null, null);
        CodCollectionResponse response = response("COLLECTED", 230_000L, "COL-1");
        when(collections.forUpdate(collectionId)).thenReturn(Optional.of(state));
        when(collections.collection(collectionId)).thenReturn(Optional.of(response));
        Instant collectedAt = Instant.now().minusSeconds(30);

        assertThat(service.confirmCollected(actor, collectionId,
                new ConfirmCodCollectionRequest(230_000L, "COL-1", collectedAt, "Carrier statement")))
                .isSameAs(response);
        verify(collections).markCollected(state, 230_000L, "COL-1", actor, collectedAt, "Carrier statement");
    }

    @Test
    void rejectsCollectedAmountMismatch() {
        when(collections.forUpdate(collectionId)).thenReturn(Optional.of(
                state("AWAITING_COLLECTION", "DELIVERED", null, null, null)));

        assertThatThrownBy(() -> service.confirmCollected(actor, collectionId,
                new ConfirmCodCollectionRequest(200_000L, "COL-1", null, null)))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("COD_AMOUNT_MISMATCH"));
        verify(collections, never()).markCollected(any(), anyLong(), anyString(), any(), any(), any());
    }

    @Test
    void rejectsCollectionBeforeCarrierVerifiedDelivery() {
        when(collections.forUpdate(collectionId)).thenReturn(Optional.of(
                state("AWAITING_COLLECTION", "SHIPPED", null, null, null)));

        assertThatThrownBy(() -> service.confirmCollected(actor, collectionId,
                new ConfirmCodCollectionRequest(230_000L, "COL-1", null, null)))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("COD_ORDER_NOT_DELIVERED"));
    }

    @Test
    void operationsRecordCollectionFailureAfterPickup() {
        CodCollectionState state = state("AWAITING_COLLECTION", "SHIPPED", null, null, null);
        when(collections.forUpdate(collectionId)).thenReturn(Optional.of(state));
        when(collections.collection(collectionId)).thenReturn(Optional.of(response("COLLECTION_FAILED", null, null)));

        service.failCollection(actor, collectionId, new FailCodCollectionRequest("Buyer refused delivery", null));

        verify(collections).markFailed(eq(state), eq("Buyer refused delivery"), eq(actor), any(Instant.class));
    }

    @Test
    void reconciliationRequiresCollectedState() {
        when(collections.forUpdate(collectionId)).thenReturn(Optional.of(
                state("AWAITING_COLLECTION", "DELIVERED", null, null, null)));

        assertThatThrownBy(() -> service.reconcile(actor, collectionId,
                new ReconcileCodCollectionRequest("REC-1", null, null)))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("COD_COLLECTION_NOT_RECONCILABLE"));
    }

    @Test
    void reconciliationOnlyRecordsFinanceEvidenceAndNeverPaysTheSeller() {
        CodCollectionState state = state("COLLECTED", "DELIVERED", 230_000L, "COL-1", null);
        CodCollectionResponse response = response("RECONCILED", 230_000L, "COL-1");
        Instant reconciledAt = Instant.now().minusSeconds(10);
        when(collections.forUpdate(collectionId)).thenReturn(Optional.of(state));
        when(collections.collection(collectionId)).thenReturn(Optional.of(response));

        assertThat(service.reconcile(actor, collectionId,
                new ReconcileCodCollectionRequest("REC-1", reconciledAt, "Matched statement"))).isSameAs(response);

        verify(collections).reconcile(state, "REC-1", actor, reconciledAt, "Matched statement");
        verifyNoMoreInteractions(ignoreStubs(collections));
    }

    @Test
    void repeatedCollectionConfirmationWithSameFactsIsIdempotent() {
        when(collections.forUpdate(collectionId)).thenReturn(Optional.of(
                state("COLLECTED", "DELIVERED", 230_000L, "COL-1", null)));
        when(collections.collection(collectionId)).thenReturn(Optional.of(response("COLLECTED", 230_000L, "COL-1")));

        service.confirmCollected(actor, collectionId, new ConfirmCodCollectionRequest(230_000L, "COL-1", null, null));
        verify(collections, never()).markCollected(any(), anyLong(), anyString(), any(), any(), any());
    }

    @Test
    void realCarrierDeliveryMarksCodCollectedBySystemAndLeavesReconciliationToFinance() {
        CodCollectionState state = state("AWAITING_COLLECTION", "DELIVERED", null, null, null);
        when(collections.forUpdateByShopOrder(shopOrderId)).thenReturn(Optional.of(state));
        Instant at = Instant.now();

        service.collectedByCarrier(shopOrderId, "MANUAL:VN123", at, false);

        verify(collections).markCollected(state, 230_000L, "MANUAL:VN123", null, at, "Carrier delivery event");
        verify(collections, never()).reconcile(any(), any(), any(), any(), any());
    }

    @Test
    void simulatedCarrierDeliveryAlsoRecordsTheRemittanceWithoutActor() {
        CodCollectionState awaiting = state("AWAITING_COLLECTION", "DELIVERED", null, null, null);
        CodCollectionState collected = state("COLLECTED", "DELIVERED", 230_000L, "MOCK:MOCK-FC1", null);
        when(collections.forUpdateByShopOrder(shopOrderId)).thenReturn(Optional.of(awaiting));
        when(collections.forUpdate(collectionId)).thenReturn(Optional.of(collected));
        Instant at = Instant.now();

        service.collectedByCarrier(shopOrderId, "MOCK:MOCK-FC1", at, true);

        var order = inOrder(collections);
        order.verify(collections).markCollected(awaiting, 230_000L, "MOCK:MOCK-FC1", null, at, "Carrier delivery event");
        order.verify(collections).reconcile(collected, "SIMULATED-REMITTANCE:MOCK:MOCK-FC1", null, at,
                "Simulated carrier remittance");
    }

    @Test
    void repeatedCarrierDeliveryDoesNotCollectTwice() {
        when(collections.forUpdateByShopOrder(shopOrderId)).thenReturn(Optional.of(
                state("RECONCILED", "COMPLETED", 230_000L, "MOCK:1", "REC-1")));

        service.collectedByCarrier(shopOrderId, "MOCK:1", Instant.now(), true);

        verify(collections, never()).markCollected(any(), anyLong(), anyString(), any(), any(), any());
        verify(collections, never()).reconcile(any(), any(), any(), any(), any());
    }

    @Test
    void everyPlatformMutationRequiresAPlatformPermission() throws Exception {
        for (String name : List.of("confirmCollected", "failCollection", "reconcile")) {
            Method method = Arrays.stream(CodOperationsService.class.getMethods())
                    .filter(m -> m.getName().equals(name)).findFirst().orElseThrow();
            String rule = method.getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class).value();
            assertThat(rule).contains("@platformAuthorization").doesNotContain("shopAuthorization");
        }
        assertThat(CodOperationsService.class.getMethod("reconcile", UUID.class, UUID.class,
                ReconcileCodCollectionRequest.class).getAnnotation(
                org.springframework.security.access.prepost.PreAuthorize.class).value())
                .contains("platform.cod.reconcile");
    }

    @Test
    void shopServiceExposesNoCodMutation() {
        assertThat(Arrays.stream(CodPaymentService.class.getDeclaredMethods())
                .filter(m -> java.lang.reflect.Modifier.isPublic(m.getModifiers())).map(Method::getName))
                .containsExactlyInAnyOrder("list", "collection");
    }

    private CodCollectionState state(String status, String shopOrderStatus, Long amount,
                                     String collectionReference, String reconciliationReference) {
        return new CodCollectionState(collectionId, paymentId, orderId, shopOrderId, shopId,
                status, 230_000L, amount, collectionReference, null, reconciliationReference,
                amount == null ? null : Instant.now().minusSeconds(60), null, Instant.now().minusSeconds(3600),
                0, shopOrderStatus, "AWAITING_COLLECTION");
    }

    private CodCollectionResponse response(String status, Long amount, String reference) {
        Instant now = Instant.now();
        return new CodCollectionResponse(collectionId, paymentId, orderId, "ORD-1", shopOrderId,
                "ORD-1-S01", shopId, status, 230_000L, amount, "VND",
                "COLLECTED".equals(status) ? "PAID" : "AWAITING_COLLECTION", reference,
                null, amount == null ? null : now, null, null, null, null, null, 1, now, now, List.of());
    }
}
