package com.fashioncommerce.fashioncommercebackend.finance.settlement;

import com.fashioncommerce.fashioncommercebackend.commerce.completion.ClaimWindowPolicy;
import com.fashioncommerce.fashioncommercebackend.commerce.completion.OrderCompletionService;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import com.fashioncommerce.fashioncommercebackend.finance.FinancePostingService;
import com.fashioncommerce.fashioncommercebackend.finance.ShopFinanceRepository;
import com.fashioncommerce.fashioncommercebackend.finance.settlement.SettlementRepository.Candidate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SettlementReleaseServiceTests {
    private final SettlementRepository settlements = mock(SettlementRepository.class);
    private final OrderCompletionService completion = mock(OrderCompletionService.class);
    private final FinancePostingService finance = mock(FinancePostingService.class);
    private final UUID shopOrderId = UUID.randomUUID(), shopId = UUID.randomUUID(), codId = UUID.randomUUID();
    private SettlementReleaseService service;

    @BeforeEach
    void setUp() {
        service = new SettlementReleaseService(settlements, completion, finance, mock(NotificationRepository.class),
                mock(PlatformTransactionManager.class));
        when(settlements.candidates(anyInt())).thenReturn(List.of(candidate("MOCK")));
    }

    @Test
    void sandboxReleaseIsSimulatedAndNeverPostsToTheLedger() {
        when(settlements.lockEligible(shopOrderId)).thenReturn(Optional.of(candidate("GHN_STAGING")));
        when(settlements.insertRelease(any(), eq("SANDBOX_SIMULATED"))).thenReturn(true);

        assertThat(service.runOnce().released()).isEqualTo(1);
        verifyNoInteractions(finance);
    }

    @Test
    void manualReleaseIsAlsoSimulatedExactlyOnce() {
        when(settlements.lockEligible(shopOrderId)).thenReturn(Optional.of(candidate("MANUAL")));
        when(settlements.insertRelease(any(), eq("SANDBOX_SIMULATED"))).thenReturn(true, false);

        service.runOnce();
        service.runOnce();

        verifyNoInteractions(finance);
    }

    @Test
    void conditionsAreRecheckedUnderLock() {
        when(settlements.lockEligible(shopOrderId)).thenReturn(Optional.empty()); // e.g. a return opened meanwhile
        assertThat(service.runOnce().released()).isZero();
        verify(settlements, never()).insertRelease(any(), any());
        verifyNoInteractions(finance);
    }

    @Test
    void ledgerGuardRefusesSandboxOrdersWhoeverCallsIt() {
        ShopFinanceRepository ledger = mock(ShopFinanceRepository.class);
        when(ledger.sandboxShopOrder(shopOrderId)).thenReturn(true);
        FinancePostingService posting = new FinancePostingService(ledger);

        assertThatThrownBy(() -> posting.settleCod(shopId, shopOrderId, codId, null, Instant.now()))
                .isInstanceOf(IllegalStateException.class);
        posting.recordRefund(shopId, shopOrderId, UUID.randomUUID(), 10_000, null, Instant.now());
        verify(ledger, never()).settleCod(any(), any(), any(), any(), any());
        verify(ledger, never()).recordRefund(any(), any(), any(), anyLong(), any(), any());
    }

    @Test
    void claimWindowUsesShopDaysUnlessADemoOverrideIsSet() {
        Instant delivered = Instant.now().minus(Duration.ofDays(3));
        assertThat(new ClaimWindowPolicy("").isOpen(delivered, 7, Instant.now())).isTrue();
        assertThat(new ClaimWindowPolicy("").isOpen(delivered, 2, Instant.now())).isFalse();
        assertThat(new ClaimWindowPolicy("").isOpen(delivered, 0, Instant.now())).isFalse();
        assertThat(new ClaimWindowPolicy("PT2M").overrideSeconds()).isEqualTo(120);
        assertThat(new ClaimWindowPolicy("PT2M").isOpen(Instant.now().minusSeconds(30), 7, Instant.now())).isTrue();
        assertThat(new ClaimWindowPolicy("").overrideSeconds()).isNull();
    }

    private Candidate candidate(String mode) {
        return new Candidate(shopOrderId, shopId, codId, 229_000, mode, true, true, 0);
    }
}
