package com.fashioncommerce.fashioncommercebackend.finance;

import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankAccountResponse;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankSnapshot;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountRepository;
import com.fashioncommerce.fashioncommercebackend.common.audit.AuditLogRepository;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import com.fashioncommerce.fashioncommercebackend.finance.FinanceDtos.*;
import com.fashioncommerce.fashioncommercebackend.finance.ShopFinanceRepository.FinanceRuleException;
import com.fashioncommerce.fashioncommercebackend.finance.ShopFinanceRepository.PayoutState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ShopFinanceServiceTests {
    private final ShopFinanceRepository finances = mock(ShopFinanceRepository.class);
    private final AuditLogRepository audit = mock(AuditLogRepository.class);
    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private final BankAccountRepository bankAccounts = mock(BankAccountRepository.class);
    private final BankAccountResponse verifiedBank = new BankAccountResponse(UUID.randomUUID(), "SHOP", null, null,
            "VCB", "Vietcombank", "0123456789", "NGUYEN VAN A", "VERIFIED", null, Instant.now(), 1, Instant.now(),
            null, null);
    private final UUID actor = UUID.randomUUID();
    private final UUID shopId = UUID.randomUUID();
    private final UUID payoutId = UUID.randomUUID();
    private ShopFinanceService service;

    @BeforeEach
    void setUp() {
        reset(finances, audit, notifications, bankAccounts);
        service = new ShopFinanceService(finances, audit, notifications, bankAccounts);
        lenient().when(finances.shopExists(shopId)).thenReturn(true);
        lenient().when(bankAccounts.forShop(shopId)).thenReturn(Optional.of(verifiedBank));
    }

    @Test
    void adminOverviewCombinesBalancesRecentAndLifetimeFigures() {
        var account = new FinanceAccountResponse(shopId, "VND", 300_000, 50_000, 1_000_000, 3, Instant.now());
        var recentOrders = new OrderMetrics(4, 3, 1, 0, 250_000);
        var lifetimeOrders = new OrderMetrics(20, 15, 3, 2, 240_000);
        var recentFinance = new FinancialMetrics(750_000, 37_500, 0, 0, 712_500);
        var lifetimeFinance = new FinancialMetrics(3_600_000, 180_000, 200_000, 10_000, 3_230_000);
        when(finances.account(shopId)).thenReturn(account);
        when(finances.orderMetrics(eq(shopId), any(), any())).thenReturn(recentOrders, lifetimeOrders);
        when(finances.financialMetrics(eq(shopId), any(), any())).thenReturn(recentFinance, lifetimeFinance);
        when(finances.orderStatuses(eq(shopId), eq(Instant.EPOCH), any()))
                .thenReturn(List.of(new OrderStatusResponse("COMPLETED", 15)));

        AdminShopOverviewResponse overview = service.adminOverview(shopId);

        assertThat(overview.account()).isSameAs(account);
        assertThat(overview.recentOrders()).isSameAs(recentOrders);
        assertThat(overview.recentFinance()).isSameAs(recentFinance);
        assertThat(overview.lifetimeOrders()).isSameAs(lifetimeOrders);
        assertThat(overview.lifetimeFinance()).isSameAs(lifetimeFinance);
        assertThat(overview.recentPeriod().from()).isEqualTo(overview.recentPeriod().to().minusDays(29));
        verify(finances).financialMetrics(eq(shopId), eq(Instant.EPOCH), any());
    }

    @Test
    void payoutRequestReplaysAnExistingIdempotentResultWithoutASecondMutation() {
        PayoutResponse existing = payout("REQUESTED", 0, null);
        when(finances.payoutByKey(shopId, "request-1234")).thenReturn(Optional.of(existing));

        assertThat(service.requestPayout(actor, shopId, "request-1234",
                new CreatePayoutRequest(200_000, "weekly"))).isSameAs(existing);

        verify(finances, never()).createPayout(any(), any(), anyString(), anyLong(), any(), any());
        verifyNoInteractions(audit, notifications);
    }

    @Test
    void payoutNeedsAVerifiedBankAccountAndSnapshotsIt() {
        when(finances.payoutByKey(shopId, "request-1234")).thenReturn(Optional.empty());
        when(bankAccounts.forShop(shopId)).thenReturn(Optional.of(new BankAccountResponse(UUID.randomUUID(), "SHOP",
                shopId, null, "VCB", "Vietcombank", "0123456789", "NGUYEN VAN A", "PENDING", null, null, 0,
                Instant.now(), null, null)));

        assertThatThrownBy(() -> service.requestPayout(actor, shopId, "request-1234",
                new CreatePayoutRequest(200_000, null)))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("PAYOUT_BANK_ACCOUNT_NOT_VERIFIED"));
        verify(finances, never()).createPayout(any(), any(), anyString(), anyLong(), any(), any());

        when(bankAccounts.forShop(shopId)).thenReturn(Optional.of(verifiedBank));
        when(finances.createPayout(eq(actor), eq(shopId), eq("request-1234"), eq(200_000L), any(), any()))
                .thenReturn(payout("REQUESTED", 0, null));
        service.requestPayout(actor, shopId, "request-1234", new CreatePayoutRequest(200_000, null));
        verify(finances).createPayout(actor, shopId, "request-1234", 200_000, null,
                new BankSnapshot("VCB", "0123456789", "NGUYEN VAN A"));
    }

    @Test
    void reusedIdempotencyKeyCannotChangePayoutAmount() {
        when(finances.payoutByKey(shopId, "request-1234"))
                .thenReturn(Optional.of(payout("REQUESTED", 0, null)));

        assertThatThrownBy(() -> service.requestPayout(actor, shopId, "request-1234",
                new CreatePayoutRequest(300_000, null)))
                .isInstanceOfSatisfying(ApiException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo("PAYOUT_IDEMPOTENCY_CONFLICT");
                    assertThat(ex.getStatus().value()).isEqualTo(409);
                });
    }

    @Test
    void insufficientAvailableBalanceIsReportedAsAConflict() {
        when(finances.payoutByKey(shopId, "request-1234")).thenReturn(Optional.empty());
        when(finances.createPayout(eq(actor), eq(shopId), eq("request-1234"), eq(200_000L), any(), any()))
                .thenThrow(new FinanceRuleException("PAYOUT_BALANCE_INSUFFICIENT"));

        assertThatThrownBy(() -> service.requestPayout(actor, shopId, "request-1234",
                new CreatePayoutRequest(200_000, null)))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("PAYOUT_BALANCE_INSUFFICIENT"));
        verifyNoInteractions(audit, notifications);
    }

    @Test
    void sellerCanCancelOnlyARequestedPayoutAndReleaseItsReservation() {
        PayoutState state = new PayoutState(payoutId, shopId, 200_000, "REQUESTED", 3);
        PayoutResponse cancelled = payout("CANCELLED", 4, null);
        when(finances.lockPayout(payoutId, shopId)).thenReturn(Optional.of(state));
        when(finances.payout(payoutId)).thenReturn(Optional.of(cancelled));

        assertThat(service.cancelPayout(actor, shopId, payoutId,
                new PayoutDecisionRequest(3, "Seller changed bank account"))).isSameAs(cancelled);

        verify(finances).cancelPayout(eq(state), eq(actor), eq("Seller changed bank account"), any(Instant.class));
        verify(audit).record(eq(actor), eq(shopId), eq("SHOP_PAYOUT_CANCELLED"),
                eq("SHOP_PAYOUT"), eq(payoutId), anyMap());
    }

    @Test
    void paidPayoutRequiresApproval() {
        PayoutState state = new PayoutState(payoutId, shopId, 200_000, "REQUESTED", 1);
        when(finances.lockPayout(payoutId, null)).thenReturn(Optional.of(state));

        assertThatThrownBy(() -> service.markPaid(actor, payoutId,
                new MarkPayoutPaidRequest(1, "BANK-001", null, null)))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("PAYOUT_NOT_PAYABLE"));
        verify(finances, never()).markPayoutPaid(any(), any(), anyString(), any(), any());
    }

    @Test
    void salesReportCombinesOrderLedgerAndDailyMetrics() {
        LocalDate from = LocalDate.of(2026, 10, 1);
        LocalDate to = LocalDate.of(2026, 10, 31);
        OrderMetrics orders = new OrderMetrics(12, 10, 1, 1, 250_000);
        FinancialMetrics finance = new FinancialMetrics(2_500_000, 125_000, 100_000, 5_000, 2_280_000);
        DailySalesResponse day = new DailySalesResponse(from, 1, 250_000, 12_500, 0, 237_500);
        when(finances.orderMetrics(eq(shopId), any(), any())).thenReturn(orders);
        when(finances.financialMetrics(eq(shopId), any(), any())).thenReturn(finance);
        when(finances.dailySales(eq(shopId), any(), any())).thenReturn(List.of(day));

        SalesReportResponse result = service.salesReport(shopId, from, to);

        assertThat(result.orders()).isSameAs(orders);
        assertThat(result.finance()).isSameAs(finance);
        assertThat(result.daily()).containsExactly(day);
        assertThat(result.period().timezone()).isEqualTo("Asia/Ho_Chi_Minh");
    }

    @Test
    void reportPeriodIsInclusiveAndLimitedTo366Days() {
        assertThatThrownBy(() -> service.salesReport(shopId,
                LocalDate.of(2025, 1, 1), LocalDate.of(2026, 1, 2)))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("REPORT_PERIOD_INVALID"));
        verify(finances, never()).orderMetrics(any(), any(), any());
    }

    @Test
    void platformFinanceCanReadTheVersionBeforeUpdatingSettings() {
        FinanceSettingsResponse settings = new FinanceSettingsResponse(shopId, 500, 100_000, 4, Instant.now());
        when(finances.settings(shopId)).thenReturn(Optional.of(settings));

        assertThat(service.adminSettings(shopId)).isSameAs(settings);
        verify(finances).shopExists(shopId);
    }

    @Test
    void platformSettingsCanInitializeDefaultsInsideAWritableTransaction() {
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        TransactionStatus transaction = mock(TransactionStatus.class);
        when(manager.getTransaction(any())).thenAnswer(invocation -> {
            TransactionDefinition definition = invocation.getArgument(0);
            assertThat(definition.isReadOnly()).as("Settings initializes finance rows in PostgreSQL").isFalse();
            return transaction;
        });
        FinanceSettingsResponse defaults = new FinanceSettingsResponse(shopId, 500, 100_000, 0, Instant.now());
        when(finances.settings(shopId)).thenReturn(Optional.of(defaults));
        ProxyFactory factory = new ProxyFactory(service);
        TransactionInterceptor interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(manager);
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        factory.addAdvice(interceptor);

        assertThat(((ShopFinanceService) factory.getProxy()).adminSettings(shopId)).isSameAs(defaults);

        verify(manager).commit(transaction);
        verify(finances).settings(shopId);
        verifyNoInteractions(audit, notifications);
    }

    private PayoutResponse payout(String status, long version, String reference) {
        Instant now = Instant.now();
        return new PayoutResponse(payoutId, "PAY-001", shopId, 200_000, "VND", status,
                "weekly", null, actor, null, null, null, null, reference, version, now, now);
    }
}
