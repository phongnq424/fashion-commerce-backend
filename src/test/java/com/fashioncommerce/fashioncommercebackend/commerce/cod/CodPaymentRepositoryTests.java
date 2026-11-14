package com.fashioncommerce.fashioncommercebackend.commerce.cod;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CodPaymentRepositoryTests {
    @Test
    void parentPaymentIsPaidOnlyWhenEveryActiveShopCollectionIsCollected() {
        assertThat(CodPaymentRepository.aggregatePaymentStatus(List.of("COLLECTED", "RECONCILED")))
                .isEqualTo("PAID");
        assertThat(CodPaymentRepository.aggregatePaymentStatus(List.of("COLLECTED", "AWAITING_COLLECTION")))
                .isEqualTo("AWAITING_COLLECTION");
    }

    @Test
    void parentPaymentFailsOnlyWhenEveryActiveCollectionFailed() {
        assertThat(CodPaymentRepository.aggregatePaymentStatus(
                List.of("COLLECTION_FAILED", "COLLECTION_FAILED"))).isEqualTo("FAILED");
        assertThat(CodPaymentRepository.aggregatePaymentStatus(
                List.of("COLLECTION_FAILED", "COLLECTED"))).isEqualTo("AWAITING_COLLECTION");
    }

    @Test
    void noActiveCollectionMeansCancelledPayment() {
        assertThat(CodPaymentRepository.aggregatePaymentStatus(List.of())).isEqualTo("CANCELLED");
    }
}
