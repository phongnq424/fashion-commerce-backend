package com.fashioncommerce.fashioncommercebackend.commerce.service;

import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.*;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.OrderRepository;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository.*;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ShopOrderServiceTests {
    private final ShopOrderRepository shopOrders = mock(ShopOrderRepository.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private ShopOrderService service;
    private final UUID actor = UUID.randomUUID();
    private final UUID buyer = UUID.randomUUID();
    private final UUID shopId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();
    private final UUID shopOrderId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        reset(shopOrders, orders, notifications);
        service = new ShopOrderService(shopOrders, orders, notifications);
    }

    @Test
    void confirmsPendingOrderAndNotifiesBuyer() {
        ShopOrderStateRow state = state("PENDING_CONFIRMATION");
        ShopOrderDetailResponse response = detail("PROCESSING");
        when(shopOrders.forUpdate(shopId, shopOrderId)).thenReturn(Optional.of(state));
        when(shopOrders.detail(shopId, shopOrderId)).thenReturn(Optional.of(response));
        when(shopOrders.synchronizeOrder(orderId, actor, "Shop accepted the order"))
                .thenReturn(new AggregateResult(buyer, "CONFIRMED", "PROCESSING", 230_000));

        assertThat(service.confirm(actor, shopId, shopOrderId,
                new ConfirmShopOrderRequest("Pack carefully"))).isSameAs(response);

        verify(shopOrders).transition(state, "PROCESSING", actor, "Pack carefully");
        verify(notifications).create(eq(buyer), eq("ORDER_CONFIRMED"), anyString(), anyString(),
                argThat(payload -> payload.get("shopOrderId").equals(shopOrderId.toString())));
    }

    @Test
    void sellerCancellationRestocksOnlyThatShopOrder() {
        ShopOrderStateRow state = state("PROCESSING");
        OrderRepository.ReservationRow reservation = new OrderRepository.ReservationRow(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), shopId,
                2, "COMMITTED", 8, 0);
        when(shopOrders.forUpdate(shopId, shopOrderId)).thenReturn(Optional.of(state));
        when(orders.reservationsForShopOrderUpdate(shopOrderId)).thenReturn(List.of(reservation));
        when(shopOrders.synchronizeOrder(orderId, actor, "Out of stock"))
                .thenReturn(new AggregateResult(buyer, "PROCESSING", "CANCELLED", 0));
        when(shopOrders.detail(shopId, shopOrderId)).thenReturn(Optional.of(detail("CANCELLED")));

        service.cancel(actor, shopId, shopOrderId, new CancelShopOrderRequest("Out of stock"));

        verify(orders).releaseInventoryForCancellation(List.of(reservation), actor);
        verify(shopOrders).transition(state, "CANCELLED", actor, "Out of stock");
        verify(notifications).create(eq(buyer), eq("SHOP_ORDER_CANCELLED"), anyString(),
                contains("Out of stock"), anyMap());
    }

    @Test
    void dispatchUsesConfiguredPickupAndRecipientSnapshot() {
        ShopOrderStateRow state = state("READY_TO_SHIP");
        OriginConfiguration origin = new OriginConfiguration("GHN", Map.of("addressDetail", "Warehouse"));
        ShopOrderDetailResponse detail = detail("READY_TO_SHIP");
        when(shopOrders.forUpdate(shopId, shopOrderId)).thenReturn(Optional.of(state));
        when(shopOrders.origin(shopId, "GHN")).thenReturn(origin);
        when(shopOrders.detail(shopId, shopOrderId)).thenReturn(Optional.of(detail));
        when(shopOrders.synchronizeOrder(orderId, actor, "Shop dispatched the order"))
                .thenReturn(new AggregateResult(buyer, "PROCESSING", "SHIPPED", 230_000));

        service.dispatch(actor, shopId, shopOrderId,
                new DispatchShopOrderRequest("GHN", "EXPRESS", "TRACK-1", Instant.now().plusSeconds(86_400)));

        verify(shopOrders).dispatch(eq(state), eq(origin), eq(detail.recipient()), eq("EXPRESS"), eq("TRACK-1"),
                any(Instant.class), eq(actor), any(Instant.class));
        verify(notifications).create(eq(buyer), eq("ORDER_SHIPPED"), anyString(), contains("GHN"), anyMap());
    }

    @Test
    void deliveredShipmentCompletesShopOrderAndSynchronizesParent() {
        ShopOrderStateRow state = state("SHIPPED");
        ShipmentStateRow shipment = new ShipmentStateRow(UUID.randomUUID(), shopOrderId, "OUT_FOR_DELIVERY");
        when(shopOrders.forUpdate(shopId, shopOrderId)).thenReturn(Optional.of(state));
        when(shopOrders.shipmentForUpdate(shopOrderId)).thenReturn(Optional.of(shipment));
        when(shopOrders.detail(shopId, shopOrderId)).thenReturn(Optional.of(detail("COMPLETED")));
        when(shopOrders.synchronizeOrder(orderId, actor, "Shipment delivered"))
                .thenReturn(new AggregateResult(buyer, "SHIPPED", "COMPLETED", 230_000));

        service.updateShipmentStatus(actor, shopId, shopOrderId,
                new UpdateShipmentStatusRequest(ShipmentStatus.DELIVERED, "HCM", "Received", Instant.now()));

        verify(shopOrders).updateShipment(eq(shipment), eq("DELIVERED"), eq("HCM"), eq("Received"), any());
        verify(shopOrders).transition(state, "COMPLETED", actor, "Shipment delivered");
        verify(notifications).create(eq(buyer), eq("ORDER_DELIVERED"), anyString(), anyString(), anyMap());
    }

    @Test
    void rejectsInvalidShipmentTransition() {
        ShopOrderStateRow state = state("SHIPPED");
        when(shopOrders.forUpdate(shopId, shopOrderId)).thenReturn(Optional.of(state));
        when(shopOrders.shipmentForUpdate(shopOrderId)).thenReturn(Optional.of(
                new ShipmentStateRow(UUID.randomUUID(), shopOrderId, "PICKED_UP")));

        assertThatThrownBy(() -> service.updateShipmentStatus(actor, shopId, shopOrderId,
                new UpdateShipmentStatusRequest(ShipmentStatus.DELIVERED, null, null, null)))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SHIPMENT_TRANSITION_INVALID"));
        verify(shopOrders, never()).updateShipment(any(), anyString(), any(), any(), any());
    }

    @Test
    void rejectsUnknownListStatusBeforeQueryingDatabase() {
        assertThatThrownBy(() -> service.list(shopId, "unknown", 20, 0))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SHOP_ORDER_STATUS_INVALID"));
        verifyNoInteractions(shopOrders);
    }

    private ShopOrderStateRow state(String status) {
        return new ShopOrderStateRow(shopOrderId, orderId, shopId, status, 30_000,
                buyer, "CONFIRMED");
    }

    private ShopOrderDetailResponse detail(String status) {
        RecipientSnapshot recipient = new RecipientSnapshot("Buyer", "0900000000", "Address", null,
                "Ward", "District", "HCM", "79", null, "VN");
        return new ShopOrderDetailResponse(shopOrderId, orderId, "ORD-1", shopId, "ORD-1-S01",
                status, buyer, PaymentMethod.COD, "VND", recipient, 200_000, 30_000,
                0, 230_000, null, null, Instant.now(), null, null, null, List.of(), null);
    }
}
