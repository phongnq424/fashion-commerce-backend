package com.fashioncommerce.fashioncommercebackend.finance.settlement;

import com.fashioncommerce.fashioncommercebackend.commerce.completion.ClaimWindowPolicy;
import com.fashioncommerce.fashioncommercebackend.commerce.completion.OrderCompletionService;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import com.fashioncommerce.fashioncommercebackend.finance.FinancePostingService;
import com.fashioncommerce.fashioncommercebackend.finance.ShopFinanceRepository;
import com.fashioncommerce.fashioncommercebackend.finance.settlement.SettlementRepository.Candidate;
import com.fashioncommerce.fashioncommercebackend.finance.settlement.SettlementRepository.SimulatedRelease;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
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
    void testBankPaymentCreditsDemoSellerBalanceExactlyOnceWithoutCodCollection() {
        Candidate testPayment=new Candidate(shopOrderId,shopId,null,159_000,"GHN_STAGING",true,true,0,UUID.randomUUID(),true);
        when(settlements.lockEligible(shopOrderId)).thenReturn(Optional.of(testPayment));
        when(settlements.insertRelease(testPayment,"LEDGER")).thenReturn(true,false);
        assertThat(service.runOnce().released()).isOne();
        assertThat(service.runOnce().released()).isZero();
        verify(finance,times(1)).settleCod(eq(shopId),eq(shopOrderId),isNull(),isNull(),any());
    }

    @Test
    void previouslySimulatedQrReleaseIsCreditedToDemoBalanceExactlyOnce() {
        when(settlements.candidates(anyInt())).thenReturn(List.of());
        when(settlements.simulatedReleases(anyInt())).thenReturn(List.of(new SimulatedRelease(shopId,shopOrderId,null)));
        when(settlements.markPosted(shopOrderId)).thenReturn(true,false);
        assertThat(service.runOnce().creditedSimulated()).isOne();
        assertThat(service.runOnce().creditedSimulated()).isZero();
        verify(finance,times(1)).settleCod(eq(shopId),eq(shopOrderId),isNull(),isNull(),any());
    }

    @Test
    void sandboxReleaseCreditsTheLedgerOnce() {
        when(settlements.lockEligible(shopOrderId)).thenReturn(Optional.of(candidate("GHN_STAGING")));
        when(settlements.insertRelease(any(), eq("LEDGER"))).thenReturn(true);

        assertThat(service.runOnce().released()).isEqualTo(1);
        verify(finance).settleCod(eq(shopId), eq(shopOrderId), eq(codId), isNull(), any());
    }

    @Test
    void aSecondRunNeverCreditsTheSameOrderAgain() {
        when(settlements.lockEligible(shopOrderId)).thenReturn(Optional.of(candidate("MANUAL")));
        when(settlements.insertRelease(any(), eq("LEDGER"))).thenReturn(true, false);

        service.runOnce();
        service.runOnce();

        verify(finance, times(1)).settleCod(any(), any(), any(), any(), any());
    }

    @Test
    void conditionsAreRecheckedUnderLock() {
        when(settlements.lockEligible(shopOrderId)).thenReturn(Optional.empty()); // e.g. a return opened meanwhile
        assertThat(service.runOnce().released()).isZero();
        verify(settlements, never()).insertRelease(any(), any());
        verifyNoInteractions(finance);
    }

    @Test
    void releasesRecordedAsSimulationsAreCreditedExactlyOnce() {
        when(settlements.candidates(anyInt())).thenReturn(List.of());
        SimulatedRelease simulated = new SimulatedRelease(shopId, shopOrderId, codId);
        when(settlements.simulatedReleases(anyInt())).thenReturn(List.of(simulated));
        when(settlements.markPosted(shopOrderId)).thenReturn(true, false);

        assertThat(service.runOnce().creditedSimulated()).isOne();
        assertThat(service.runOnce().creditedSimulated()).isZero();
        verify(finance, times(1)).settleCod(eq(shopId), eq(shopOrderId), eq(codId), isNull(), any());
    }

    @Test
    void oneFailingOrderDoesNotStopTheOthers() {
        UUID otherOrder = UUID.randomUUID();
        Candidate other = new Candidate(otherOrder, shopId, UUID.randomUUID(), 100_000, "MOCK", true, true, 0);
        when(settlements.candidates(anyInt())).thenReturn(List.of(candidate("MOCK"), other));
        when(settlements.lockEligible(shopOrderId)).thenReturn(Optional.of(candidate("MOCK")));
        when(settlements.lockEligible(otherOrder)).thenReturn(Optional.of(other));
        when(settlements.insertRelease(any(), eq("LEDGER"))).thenReturn(true);
        doThrow(new IllegalStateException("broken")).when(finance)
                .settleCod(any(), eq(shopOrderId), any(), any(), any());

        assertThat(service.runOnce().released()).isOne();
        verify(finance).settleCod(any(), eq(otherOrder), any(), any(), any());
    }

    @Test
    void settlementCatchesUpRefundsThatWereNeverPosted() {
        ShopFinanceRepository ledger = mock(ShopFinanceRepository.class);
        UUID refundId = UUID.randomUUID();
        Instant refundedAt = Instant.parse("2026-12-17T10:00:00Z");
        when(ledger.succeededRefunds(shopOrderId))
                .thenReturn(List.of(new ShopFinanceRepository.SucceededRefund(refundId, 50_000, refundedAt)));
        FinancePostingService posting = new FinancePostingService(ledger);

        posting.settleCod(shopId, shopOrderId, codId, null, Instant.now());

        var order = inOrder(ledger);
        order.verify(ledger).settleCod(eq(shopId), eq(shopOrderId), eq(codId), isNull(), any());
        order.verify(ledger).recordRefund(shopId, shopOrderId, refundId, 50_000, null, refundedAt);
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
