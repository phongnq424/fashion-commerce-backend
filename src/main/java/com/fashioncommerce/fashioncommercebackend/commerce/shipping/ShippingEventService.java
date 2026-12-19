package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import com.fashioncommerce.fashioncommercebackend.commerce.cod.CodOperationsService;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository.ShipmentStateRow;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository.ShopOrderStateRow;
import com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingRepository.ShipmentRecord;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Single entry point for carrier facts (GHN webhook, GHN polling, mock/manual simulator).
 * Every event goes through the idempotent inbox, so duplicates and replays are harmless, and only
 * forward state moves are applied. Delivery facts drive the shop order and COD collection; they
 * never complete the order or pay the seller directly.
 */
@Service
public class ShippingEventService {
    public enum Outcome { APPLIED, IGNORED, DUPLICATE }

    /** Carriers that move no real cash: their COD is collected and remitted by the system (see V39). */
    static final Set<String> SIMULATED_MODES = Set.of("MOCK", "GHN_STAGING");

    private final ShippingRepository shipments;
    private final ShopOrderRepository orders;
    private final CodOperationsService cod;
    private final NotificationRepository notifications;
    private final JdbcTemplate jdbc;

    public ShippingEventService(ShippingRepository shipments, ShopOrderRepository orders, CodOperationsService cod,
                                NotificationRepository notifications, JdbcTemplate jdbc) {
        this.shipments = shipments;
        this.orders = orders;
        this.cod = cod;
        this.notifications = notifications;
        this.jdbc = jdbc;
    }

    @Transactional
    public Outcome apply(CarrierEvent event) {
        ShipmentRecord shipment = shipments.byId(event.shipmentId(), true).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "SHIPMENT_NOT_FOUND", "Shipment not found"));
        if (!shipment.confirmed()) throw new ApiException(HttpStatus.CONFLICT,
                "SHIPMENT_NOT_CONFIRMED", "Carrier booking has not been confirmed yet");
        if (!shipments.recordInbox(shipment.id(), event.source(), event.externalKey(), event.providerStatus(),
                event.occurredAt())) {
            return Outcome.DUPLICATE;
        }
        String next = ShippingStatus.normalize(event.providerStatus());
        if (next == null || !ShippingStatus.canTransition(shipment.status(), next)) {
            shipments.markInbox(event.source(), event.externalKey(), "IGNORED");
            return Outcome.IGNORED;
        }
        orders.updateShipment(new ShipmentStateRow(shipment.id(), shipment.shopOrderId(), shipment.status()), next,
                event.location(), description(event), event.occurredAt());
        shipments.setLastProviderStatus(shipment.id(), event.providerStatus());
        applyOrderEffects(shipment, next, event);
        shipments.markInbox(event.source(), event.externalKey(), "APPLIED");
        return Outcome.APPLIED;
    }

    private void applyOrderEffects(ShipmentRecord shipment, String next, CarrierEvent event) {
        ShopOrderStateRow order = orders.forUpdate(shipment.shopId(), shipment.shopOrderId()).orElseThrow();
        UUID actor = event.actor();
        if (ShippingStatus.HANDED_OVER.contains(next) && "READY_TO_SHIP".equals(order.status())) {
            orders.transition(order, "SHIPPED", actor, "Carrier pickup verified (" + shipment.mode() + ")");
            shipments.markShipped(shipment.id(), event.occurredAt());
            orders.synchronizeOrder(order.orderId(), actor, "Carrier pickup verified");
            notifyBuyer(order, "ORDER_SHIPPED", "Đơn hàng đang được giao",
                    "Đơn vị vận chuyển đã lấy hàng.", "SHIPPED");
            order = orders.forUpdate(shipment.shopId(), shipment.shopOrderId()).orElseThrow();
        }
        switch (next) {
            case ShippingStatus.DELIVERED -> {
                if ("SHIPPED".equals(order.status())) {
                    orders.transition(order, "DELIVERED", actor, "Carrier delivery verified");
                    orders.synchronizeOrder(order.orderId(), actor, "Carrier delivery verified");
                }
                cod.collectedByCarrier(shipment.shopOrderId(), shipment.mode() + ":" + shipment.trackingNumber(),
                        event.occurredAt(), SIMULATED_MODES.contains(shipment.mode()));
                notifyBuyer(order, "ORDER_DELIVERED", "Đơn hàng đã giao thành công",
                        "Vui lòng kiểm tra và bấm \"Đã nhận được hàng\" nếu hàng đúng mô tả.", "DELIVERED");
            }
            case ShippingStatus.DELIVERY_FAILED -> notifyBuyer(order, "ORDER_DELIVERY_FAILED",
                    "Giao hàng chưa thành công", "Đơn vị vận chuyển sẽ liên hệ giao lại.", order.status());
            case ShippingStatus.RETURNED -> {
                cod.failedByCarrier(shipment.shopOrderId(), "Carrier returned the parcel to the seller",
                        event.occurredAt());
                notifyBuyer(order, "ORDER_DELIVERY_RETURNED", "Đơn hàng đã hoàn về shop",
                        "Đơn vị vận chuyển đã hoàn hàng về shop.", order.status());
                notifyShop(order, "SHIPMENT_RETURNED", "Hàng đã hoàn về shop",
                        "Kiểm tra hàng hoàn và liên hệ vận hành nền tảng nếu có sai lệch.");
            }
            case ShippingStatus.CANCELLED -> notifyShop(order, "SHIPMENT_CANCELLED", "Vận đơn đã bị hủy",
                    "Hãng vận chuyển đã hủy vận đơn. Shop có thể tạo yêu cầu vận chuyển mới.");
            case ShippingStatus.EXCEPTION -> notifyShop(order, "SHIPMENT_EXCEPTION", "Vận đơn gặp sự cố",
                    "Vận hành nền tảng đang xử lý sự cố với hãng vận chuyển.");
            default -> { }
        }
    }

    private static String description(CarrierEvent event) {
        String base = event.source() + ": " + event.providerStatus();
        return event.description() == null || event.description().isBlank() ? base : base + " - " + event.description();
    }

    private void notifyBuyer(ShopOrderStateRow order, String type, String title, String body, String status) {
        notifications.create(order.buyerId(), type, title, body, Map.of(
                "orderId", order.orderId().toString(), "shopOrderId", order.id().toString(),
                "shopId", order.shopId().toString(), "status", status));
    }

    private void notifyShop(ShopOrderStateRow order, String type, String title, String body) {
        jdbc.queryForList("select owner_user_id from shops where id=?", UUID.class, order.shopId())
                .forEach(owner -> notifications.create(owner, type, title, body, Map.of(
                        "shopOrderId", order.id().toString(), "shopId", order.shopId().toString())));
    }

    public record CarrierEvent(UUID shipmentId, String source, String externalKey, String providerStatus,
                               Instant occurredAt, UUID actor, String location, String description) { }
}
