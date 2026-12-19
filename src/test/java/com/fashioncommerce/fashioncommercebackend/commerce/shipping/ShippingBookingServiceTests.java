package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.*;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository.OriginConfiguration;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository.ShopOrderStateRow;
import com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingDtos.ParcelRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingRepository.ShipmentRecord;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ShippingBookingServiceTests {
    private final ShopOrderRepository orders = mock(ShopOrderRepository.class);
    private final ShippingRepository shipments = mock(ShippingRepository.class);
    private final ShippingProvider ghn = mock(ShippingProvider.class);
    private final UUID shopId = UUID.randomUUID(), shopOrderId = UUID.randomUUID(), orderId = UUID.randomUUID();
    private final UUID shipmentId = UUID.randomUUID(), buyer = UUID.randomUUID();
    private final String baseCode = "FC" + shopOrderId.toString().replace("-", "");
    private ShippingBookingService service;

    @BeforeEach
    void setUp() {
        when(ghn.mode()).thenReturn("GHN_STAGING");
        when(ghn.available()).thenReturn(true);
        when(ghn.sandbox()).thenReturn(true);
        service = new ShippingBookingService(orders, shipments, mock(PlatformTransactionManager.class),
                List.of(ghn, new MockShippingProvider(), new ManualShippingProvider()));
        when(orders.detail(shopId, shopOrderId)).thenReturn(Optional.of(detail("READY_TO_SHIP")));
        when(orders.forUpdate(shopId, shopOrderId)).thenReturn(Optional.of(
                new ShopOrderStateRow(shopOrderId, orderId, shopId, "READY_TO_SHIP", 30_000, buyer, "PROCESSING")));
        when(orders.origin(eq(shopId), anyString())).thenReturn(new OriginConfiguration("GHN", Map.of()));
    }

    @Test
    void firstRequestReservesBeforeCallingTheCarrierThenConfirms() {
        when(shipments.byShopOrderForUpdate(shopOrderId)).thenReturn(Optional.empty());
        when(ghn.book(any(), eq(baseCode))).thenReturn(new ShippingProvider.Booking("GHN1", 33_000, null, "ready_to_pick"));
        when(shipments.confirmBooking(any(), any())).thenReturn(true);

        service.request(shopId, shopOrderId, request("GHN_STAGING"));

        var order = inOrder(shipments, ghn);
        order.verify(shipments).insertReservation(any(), eq(shopOrderId), eq("GHN"), anyMap(), any(), eq(30_000L),
                eq("GHN_STAGING"), eq(baseCode));
        order.verify(ghn).book(any(), eq(baseCode));
        order.verify(shipments).confirmBooking(any(), argThat(b -> b.trackingNumber().equals("GHN1")));
    }

    @Test
    void codAmountIsTheShopOrderTotalOnlyForCodOrders() {
        when(shipments.byShopOrderForUpdate(shopOrderId)).thenReturn(Optional.empty());
        when(ghn.book(any(), any())).thenReturn(new ShippingProvider.Booking("GHN1", 1, null, "ready_to_pick"));
        service.request(shopId, shopOrderId, request("GHN_STAGING"));
        verify(ghn).book(argThat(parcel -> parcel.codMinor() == 229_000), any());
    }

    @Test
    void alreadyConfirmedBookingIsReturnedWithoutCallingTheCarrierAgain() {
        when(shipments.byShopOrderForUpdate(shopOrderId)).thenReturn(Optional.of(record("CREATED", "CONFIRMED", 1)));

        service.request(shopId, shopOrderId, request("GHN_STAGING"));

        verify(ghn, never()).book(any(), any());
        verify(shipments, never()).insertReservation(any(), any(), any(), any(), any(), anyLong(), any(), any());
    }

    @Test
    void timeoutLeavesBookingUncertainAndRetryReusesTheSameCode() {
        when(shipments.byShopOrderForUpdate(shopOrderId)).thenReturn(Optional.empty());
        when(ghn.book(any(), eq(baseCode))).thenThrow(new ShippingProviderException("GHN_STAGING_UNAVAILABLE", true));

        assertThatThrownBy(() -> service.request(shopId, shopOrderId, request("GHN_STAGING")))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getStatus().value()).isEqualTo(503));
        verify(shipments).markBookingProblem(any(), eq("UNCERTAIN"), eq("GHN_STAGING_UNAVAILABLE"));

        reset(ghn);
        when(ghn.mode()).thenReturn("GHN_STAGING");
        when(ghn.available()).thenReturn(true);
        when(shipments.byShopOrderForUpdate(shopOrderId)).thenReturn(Optional.of(record("REQUESTED", "UNCERTAIN", 1)));
        when(ghn.book(any(), eq(baseCode))).thenReturn(new ShippingProvider.Booking("GHN1", 1, null, "ready_to_pick"));

        service.request(shopId, shopOrderId, request("GHN_STAGING"));

        verify(shipments).markPending(shipmentId);
        verify(ghn).book(any(), eq(baseCode));
    }

    @Test
    void pendingBookingCannotSwitchCarrierMode() {
        when(shipments.byShopOrderForUpdate(shopOrderId)).thenReturn(Optional.of(record("REQUESTED", "UNCERTAIN", 1)));

        assertThatThrownBy(() -> service.request(shopId, shopOrderId, request("MOCK")))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SHIPMENT_ALREADY_REQUESTED"));
        verify(ghn, never()).book(any(), any());
    }

    @Test
    void cancelledCarrierOrderIsRebookedWithANewCode() {
        when(shipments.byShopOrderForUpdate(shopOrderId)).thenReturn(Optional.of(record("CANCELLED", "CONFIRMED", 1)));
        when(ghn.book(any(), eq(baseCode + "R2"))).thenReturn(new ShippingProvider.Booking("GHN2", 1, null, "ready_to_pick"));

        service.request(shopId, shopOrderId, request("GHN_STAGING"));

        verify(shipments).reopenForNewAttempt(eq(shipmentId), eq("GHN"), anyMap(), any(), eq("GHN_STAGING"), eq(2),
                eq(baseCode + "R2"));
        assertThat((baseCode + "R20").length()).isLessThanOrEqualTo(50);
    }

    @Test
    void shopCannotRequestShippingBeforePacking() {
        when(orders.detail(shopId, shopOrderId)).thenReturn(Optional.of(detail("PROCESSING")));
        assertThatThrownBy(() -> service.request(shopId, shopOrderId, request("MOCK")))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getCode()).isEqualTo("SHOP_ORDER_NOT_READY"));
    }

    @Test
    void manualBookingNeedsTheCarrierTrackingNumber() {
        assertThatThrownBy(() -> service.request(shopId, shopOrderId, request("MANUAL")))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("TRACKING_NUMBER_REQUIRED"));
    }

    @Test
    void mockQuoteIsFreeAndDeterministic() {
        var quote = service.quote(shopId, shopOrderId, request("MOCK"));
        assertThat(quote.sandbox()).isTrue();
        assertThat(quote.feeMinor()).isEqualTo(service.quote(shopId, shopOrderId, request("MOCK")).feeMinor());
        assertThat(service.modes()).extracting(ShippingDtos.ShippingModeResponse::mode)
                .containsExactly("MOCK", "GHN_STAGING", "MANUAL");
    }

    @Test
    void newOrderKeepsCheckoutCarrierAndBuyerTotalWhenSellerChangesPackage() {
        var old = detail("READY_TO_SHIP");
        var plan = ShippingPricing.estimate("GHN", List.of(new ShippingPricing.Item(1, 300, 300, 200, 30)));
        var order = new ShopOrderDetailResponse(old.id(), old.orderId(), old.orderNumber(), old.shopId(),
                old.shopOrderNumber(), old.status(), old.buyerId(), old.paymentMethod(), old.currency(),
                old.recipient(), old.itemsSubtotalMinor(), old.shippingFeeMinor(), old.discountTotalMinor(),
                old.totalMinor(), old.buyerNote(), old.sellerNote(), old.placedAt(), old.confirmedAt(),
                old.cancelledAt(), old.completedAt(), old.items(), old.shipment(), plan);
        when(orders.detail(shopId, shopOrderId)).thenReturn(Optional.of(order));
        assertThatThrownBy(() -> service.quote(shopId, shopOrderId, request("GHN_STAGING")))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SHIPMENT_PLAN_MISMATCH"));
        var sameParcel = new ParcelRequest(plan.carrierCode(), plan.mode(), plan.weightGram(),
                plan.lengthCm(), plan.widthCm(), plan.heightCm(), null, null, null, null);
        assertThat(service.quote(shopId, shopOrderId, sameParcel).feeMinor()).isEqualTo(plan.feeMinor());
        var changedQuote = service.quote(shopId, shopOrderId, request("MOCK"));
        assertThat(changedQuote.feeMinor()).isGreaterThan(plan.feeMinor());
        when(shipments.byShopOrderForUpdate(shopOrderId)).thenReturn(Optional.empty());
        when(shipments.confirmBooking(any(), any())).thenReturn(true);
        var booked = service.request(shopId, shopOrderId, request("MOCK"));
        assertThat(booked.totalMinor()).isEqualTo(order.totalMinor());
        assertThat(booked.shippingPlan()).isEqualTo(plan);
        verify(shipments).saveParcel(any(), eq(request("MOCK")));
    }

    @Test
    void uncertainRequestCannotChangePackageWhileReusingTheCarrierCode() {
        var prior = record("REQUESTED", "UNCERTAIN", 1);
        var saved = new ShipmentRecord(prior.id(), prior.shopOrderId(), prior.shopId(), prior.orderId(),
                prior.status(), prior.mode(), prior.requestState(), prior.trackingNumber(), prior.clientOrderCode(),
                prior.carrierCode(), prior.bookingAttempt(), prior.lastProviderStatus(), prior.lastProviderError(),
                prior.providerFeeMinor(), new ParcelRequest("GHN", "GHN_STAGING", 1000, 30, 20, 8, null, null, null, null));
        when(shipments.byShopOrderForUpdate(shopOrderId)).thenReturn(Optional.of(saved));
        assertThatThrownBy(() -> service.request(shopId, shopOrderId, request("GHN_STAGING")))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SHIPMENT_PARCEL_LOCKED"));
        verify(ghn, never()).book(any(), any());
    }

    private ParcelRequest request(String mode) {
        return new ParcelRequest("GHN", mode, 800, 30, 20, 5, null, null, null, null);
    }

    private ShipmentRecord record(String status, String requestState, int attempt) {
        return new ShipmentRecord(shipmentId, shopOrderId, shopId, orderId, status, "GHN_STAGING", requestState,
                "CONFIRMED".equals(requestState) ? "GHN1" : null, baseCode, "GHN", attempt, null, null, null);
    }

    private ShopOrderDetailResponse detail(String status) {
        return new ShopOrderDetailResponse(shopOrderId, orderId, "ORD-1", shopId, "ORD-1-S01", status, buyer,
                PaymentMethod.COD, "VND", GhnStagingProviderTests.recipient(), 199_000, 30_000, 0, 229_000,
                null, null, Instant.now(), null, null, null,
                List.of(new OrderItemResponse(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "SKU",
                        "Áo thun", Map.of(), 199_000, 1, 0, 199_000, null)), null);
    }
}
