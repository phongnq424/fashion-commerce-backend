package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import com.fashioncommerce.fashioncommercebackend.commerce.cod.CodOperationsService;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository.ShopOrderStateRow;
import com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingEventService.CarrierEvent;
import com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingEventService.Outcome;
import com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingRepository.ShipmentRecord;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ShippingEventServiceTests {
    private final ShippingRepository shipments = mock(ShippingRepository.class);
    private final ShopOrderRepository orders = mock(ShopOrderRepository.class);
    private final CodOperationsService cod = mock(CodOperationsService.class);
    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private final UUID shipmentId = UUID.randomUUID(), shopOrderId = UUID.randomUUID(), shopId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID(), buyer = UUID.randomUUID();
    private ShippingEventService service;

    @BeforeEach
    void setUp() {
        service = new ShippingEventService(shipments, orders, cod, notifications, mock(JdbcTemplate.class));
        when(shipments.recordInbox(any(), any(), any(), any(), any())).thenReturn(true);
    }

    @Test
    void duplicateEventIsDroppedBeforeAnyStateChange() {
        shipment("IN_TRANSIT");
        when(shipments.recordInbox(any(), any(), any(), any(), any())).thenReturn(false);

        assertThat(service.apply(event("delivered"))).isEqualTo(Outcome.DUPLICATE);
        verifyNoInteractions(orders, cod);
    }

    @Test
    void staleEventIsRecordedAsIgnored() {
        shipment("OUT_FOR_DELIVERY");
        assertThat(service.apply(event("transporting"))).isEqualTo(Outcome.IGNORED);
        verify(shipments).markInbox("GHN_WEBHOOK", "k1", "IGNORED");
        verifyNoInteractions(orders, cod);
    }

    @Test
    void deliveryMovesOrderToDeliveredAndCodToCarrierCollectedButNeverCompletes() {
        shipment("OUT_FOR_DELIVERY");
        order("SHIPPED");

        assertThat(service.apply(event("delivered"))).isEqualTo(Outcome.APPLIED);

        verify(orders).updateShipment(any(), eq("DELIVERED"), any(), any(), any());
        verify(orders).transition(any(), eq("DELIVERED"), isNull(), anyString());
        verify(orders, never()).transition(any(), eq("COMPLETED"), any(), any());
        // GHN Staging là môi trường giả lập: không có tiền thật -> hệ thống ghi luôn đã chuyển tiền (đối soát)
        verify(cod).collectedByCarrier(eq(shopOrderId), eq("GHN_STAGING:GHN1"), any(), eq(true));
        verify(shipments).markInbox("GHN_WEBHOOK", "k1", "APPLIED");
    }

    @Test
    void firstPickupEventShipsAPackedOrder() {
        shipment("CREATED");
        order("READY_TO_SHIP");

        service.apply(event("picked"));

        verify(orders).transition(any(), eq("SHIPPED"), isNull(), contains("pickup"));
        verify(shipments).markShipped(eq(shipmentId), any());
    }

    @Test
    void returnedParcelMarksCodFailed() {
        shipment("RETURNING");
        order("SHIPPED");

        service.apply(event("returned"));

        verify(cod).failedByCarrier(eq(shopOrderId), anyString(), any());
        verify(cod, never()).collectedByCarrier(any(), any(), any(), anyBoolean());
    }

    @Test
    void eventsForUnconfirmedBookingsAreRejected() {
        when(shipments.byId(shipmentId, true)).thenReturn(Optional.of(new ShipmentRecord(shipmentId, shopOrderId, shopId,
                orderId, "REQUESTED", "GHN_STAGING", "UNCERTAIN", null, "FC1", "GHN", 1, null, null, null)));
        assertThatThrownBy(() -> service.apply(event("picked"))).isInstanceOf(ApiException.class);
    }

    private void shipment(String status) {
        when(shipments.byId(shipmentId, true)).thenReturn(Optional.of(new ShipmentRecord(shipmentId, shopOrderId, shopId,
                orderId, status, "GHN_STAGING", "CONFIRMED", "GHN1", "FC1", "GHN", 1, null, null, null)));
    }

    private void order(String status) {
        when(orders.forUpdate(shopId, shopOrderId)).thenReturn(Optional.of(
                new ShopOrderStateRow(shopOrderId, orderId, shopId, status, 30_000, buyer, "SHIPPED")));
    }

    private CarrierEvent event(String status) {
        return new CarrierEvent(shipmentId, "GHN_WEBHOOK", "k1", status, Instant.now(), null, null, null);
    }
}
