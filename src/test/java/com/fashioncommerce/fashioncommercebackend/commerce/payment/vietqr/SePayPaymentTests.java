package com.fashioncommerce.fashioncommercebackend.commerce.payment.vietqr;

import com.fashioncommerce.fashioncommercebackend.commerce.payment.PaymentMethodStrategy;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.OrderRepository;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import org.junit.jupiter.api.*;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class SePayPaymentTests {
    private static final String CODE="FC0123456789ABCDEF0123", SECRET="test-secret-with-at-least-32-characters";
    private final UUID payment=UUID.randomUUID(),order=UUID.randomUUID(),buyer=UUID.randomUUID(),eventId=UUID.randomUUID();
    private final VietQrRepository payments=mock(VietQrRepository.class);
    private final OrderRepository orders=mock(OrderRepository.class);
    private final NotificationRepository notifications=mock(NotificationRepository.class);
    private final VietQrProperties config=config();
    private VietQrPaymentService service;
    static VietQrProperties config() { return new VietQrProperties(true,null,"MBBank","0123456789","NGUYEN VAN A",SECRET,null,null); }
    @BeforeEach void setUp() {
        service=new VietQrPaymentService(payments,orders,notifications,config,JsonMapper.builder().build(),mock(PlatformTransactionManager.class));
        when(payments.match(any(),any(),any())).thenReturn(Optional.of(request("PENDING",Instant.now().plusSeconds(600))));
        when(payments.find(payment)).thenReturn(Optional.of(request("PENDING",Instant.now().plusSeconds(600))));
        when(payments.event(any(),any(),any(),any())).thenAnswer(invocation->new VietQrRepository.Event(eventId,"RECEIVED",invocation.getArgument(3)));
        when(orders.reservationsForUpdate(order)).thenReturn(List.of(new OrderRepository.ReservationRow(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),2,"RESERVED",5,2)));
        when(orders.reservationsComplete(eq(order),anyInt())).thenReturn(true);
    }
    private VietQrRepository.Request request(String status,Instant expiry) {
        return new VietQrRepository.Request(payment,order,buyer,159_000,status,expiry,"PENDING_PAYMENT",CODE,"MBBank","0123456789","NGUYEN VAN A","SANDBOX",CODE);
    }
    private VietQrPaymentService.Transfer transfer(long amount) {
        return new VietQrPaymentService.Transfer("SANDBOX:123",CODE,"0123456789",amount,"C","MBVCB "+CODE+" chuyen tien","SANDBOX","MBBank");
    }
    @Test void validBankCreditCommitsReservedStockAndWaitsForShopConfirmation() {
        service.receive(transfer(159_000));
        verify(orders).commitReservedInventory(anyList(),eq(buyer));
        verify(payments).markPaid(any());
        verify(payments).processed(eventId,"PAID");
        verify(orders,never()).cancelOrder(any(),any(),any(),any());
    }
    @Test void providerRetryCannotCommitStockOrNotifyTwice() {
        when(payments.event(any(),any(),any(),any())).thenAnswer(invocation->new VietQrRepository.Event(eventId,"PROCESSED",invocation.getArgument(3)));
        service.receive(transfer(159_000));
        verify(orders,never()).commitReservedInventory(any(),any());
        verify(payments,never()).markPaid(any());
        verifyNoInteractions(notifications);
    }
    @Test void reusedTransactionIdWithDifferentFactsIsRejected() {
        when(payments.event(any(),any(),any(),any())).thenReturn(new VietQrRepository.Event(eventId,"PROCESSED","wrong-hash"));
        assertThatThrownBy(()->service.receive(transfer(159_000))).hasMessageContaining("conflicting");
        verify(payments,never()).markPaid(any());
    }
    @Test void wrongAmountIsVisibleToFinanceWithoutPayingTheOrder() {
        service.receive(transfer(158_000));
        verify(payments).review(any(),any(),eq("AMOUNT_MISMATCH"),eq(158_000L),any(),any());
        verify(orders,never()).commitReservedInventory(any(),any());
        verify(payments,never()).markPaid(any());
    }
    @Test void incompleteInventoryCannotBePaidEvenWhenOtherLinesRemainReserved() {
        when(orders.reservationsComplete(eq(order),anyInt())).thenReturn(false);
        service.receive(transfer(159_000));
        verify(payments).review(any(),any(),eq("INVENTORY_REVIEW"),anyLong(),any(),any());
        verify(payments,never()).markPaid(any());
    }
    @Test void lateCreditCancelsPendingOrderAndOpensRefundReview() {
        var expired=request("PENDING",Instant.now().minusSeconds(1));
        when(payments.find(payment)).thenReturn(Optional.of(expired));
        service.receive(transfer(159_000));
        verify(orders).releaseInventoryForCancellation(any(),eq(buyer));
        verify(orders).cancelOrder(eq(order),eq(buyer),eq("PENDING_PAYMENT"),any());
        verify(payments).markExpired(payment);
        verify(payments).review(any(),any(),eq("LATE_OR_CANCELLED_PAYMENT"),anyLong(),any(),any());
        verify(payments,never()).markPaid(any());
    }
    @Test void aSecondDistinctTransferForPaidOrderNeedsRefundReview() {
        when(payments.find(payment)).thenReturn(Optional.of(request("PAID",Instant.now().plusSeconds(600))));
        service.receive(transfer(159_000));
        verify(payments).review(any(),any(),eq("EXTRA_PAYMENT"),anyLong(),any(),any());
        verify(payments,never()).markPaid(any());
    }
    @Test void sandboxCallbackCannotPayProductionOrder() {
        var r=request("PENDING",Instant.now().plusSeconds(600));
        var live=new VietQrRepository.Request(r.id(),r.orderId(),r.buyerId(),r.amount(),r.status(),r.expiresAt(),r.orderStatus(),r.code(),r.bankCode(),r.bankAccount(),r.accountName(),"PRODUCTION",r.content());
        assertThat(service.problem(live,transfer(159_000),Instant.now())).isEqualTo("ENVIRONMENT_MISMATCH");
    }
    @Test void outgoingTransfersNeverPayOrders() {
        var t=transfer(159_000);
        service.receive(new VietQrPaymentService.Transfer(t.eventId(),t.orderCode(),t.bankAccount(),t.amount(),"D",t.content(),t.environment(),t.gateway()));
        verify(payments).processed(eventId,"OUTGOING_TRANSFER");
        verify(payments,never()).markPaid(any());
    }
    @Test void wrongOwnerCannotReadPaymentOrTriggerExpiry() {
        assertThatThrownBy(()->service.view(UUID.randomUUID(),payment,true)).hasMessageContaining("not found");
        verify(payments,never()).lockOrder(any());
    }
    @Test void identicalAccountNumberAtAnotherBankDoesNotPayTheOrder() {
        var t=transfer(159_000);
        service.receive(new VietQrPaymentService.Transfer(t.eventId(),t.orderCode(),t.bankAccount(),t.amount(),t.type(),t.content(),t.environment(),"Vietcombank"));
        verify(payments).review(any(),any(),eq("ACCOUNT_MISMATCH"),anyLong(),any(),any());
        verify(payments,never()).markPaid(any());
    }
    @Test void expiryIsIdempotentAndDoesNotReleasePaidOrders() {
        when(payments.find(payment)).thenReturn(Optional.of(request("PAID",Instant.now().minusSeconds(1))));
        service.expire(payment);
        verify(orders,never()).releaseInventoryForCancellation(any(),any());
        verify(payments,never()).markExpired(any());
    }
    @Test void strategyReservesTenMinutesWithoutPretendingPaymentSucceeded() {
        var strategy=new VietQrStrategy(config,payments);
        var now=Instant.now();
        var context=new PaymentMethodStrategy.PaymentContext(buyer,UUID.randomUUID(),159_000,"VND",null,now);
        var preparation=strategy.prepare(context);
        assertThat(strategy.availability(context).available()).isTrue();
        assertThat(preparation.paymentStatus()).isEqualTo("PENDING");
        assertThat(preparation.shopOrderStatus()).isEqualTo("PENDING_PAYMENT");
        assertThat(preparation.inventoryMode()).isEqualTo(PaymentMethodStrategy.InventoryMode.RESERVE);
        assertThat(preparation.expiresAt()).isEqualTo(now.plusSeconds(600));
        assertThat(preparation.providerPaymentId()).matches("FC[0-9A-F]{20}");
        assertThat(preparation.providerPaymentId()).isNotEqualTo(strategy.prepare(context).providerPaymentId());
        strategy.registered(order); verify(payments).register(order,config);
    }
    @Test void contentMayIncludeBankTextButCannotContainMultipleOrderCodes() {
        assertThat(VietQrRepository.paymentCode("MBVCB "+CODE+" chuyen tien")).isEqualTo(CODE);
        assertThat(VietQrRepository.paymentCode(CODE+" FC99999999999999999999")).isNull();
        assertThat(VietQrRepository.paymentCode("chuyen tien")).isNull();
    }
    @Test void qrUsesServerSnapshotAndHasNoBrowserSuppliedAmount() {
        assertThat(SePayQr.imageUrl(request("PENDING",Instant.now().plusSeconds(1))))
                .isEqualTo("https://vietqr.app/img?acc=0123456789&bank=MBBank&amount=159000&des="+CODE);
    }
    @Test void featureIsUnavailableWithoutCallbackCredentialsAndSecretsAreRedacted() {
        var missing=new VietQrProperties(true,null,"MBBank","0123456789","NGUYEN VAN A",null,null,null);
        assertThat(missing.configured()).isFalse();
        assertThat(config.toString()).doesNotContain(SECRET);
        assertThatThrownBy(()->new VietQrProperties(true,null,"MBBank","0123456789","NAME",SECRET,SECRET,null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new VietQrProperties(true,null,"MBBank","0123456789","NAME",SECRET,null,Duration.ofHours(1))).isInstanceOf(IllegalArgumentException.class);
    }
}
