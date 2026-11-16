package com.fashioncommerce.fashioncommercebackend.finance;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ShopFinanceRepositoryTests {
    @Test
    void finalPartialRefundReversesTheRemainingRoundedFee() {
        long first = ShopFinanceRepository.refundFeeReversal(111, 111, 333, 500, 16, 0);
        long second = ShopFinanceRepository.refundFeeReversal(111, 222, 333, 500, 16, first);
        long last = ShopFinanceRepository.refundFeeReversal(111, 333, 333, 500, 16, first + second);

        assertThat(first).isEqualTo(5);
        assertThat(second).isEqualTo(5);
        assertThat(last).isEqualTo(6);
        assertThat(first + second + last).isEqualTo(16);
    }
}
