package com.fashioncommerce.fashioncommercebackend.commerce.service;

import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.*;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.OrderRepository;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository.*;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Service
public class ShopOrderService {
    private static final Set<String> SHOP_ORDER_STATUSES = Set.of(
            "PENDING_PAYMENT", "PENDING_CONFIRMATION", "PROCESSING", "READY_TO_SHIP",
            "SHIPPED", "DELIVERED", "COMPLETED", "CANCELLED", "RETURNED");
    private static final Map<String, Set<String>> SHIPMENT_TRANSITIONS = Map.of(
            "PICKED_UP", Set.of("IN_TRANSIT", "DELIVERY_FAILED"),
            "IN_TRANSIT", Set.of("OUT_FOR_DELIVERY", "DELIVERED", "DELIVERY_FAILED"),
            "OUT_FOR_DELIVERY", Set.of("DELIVERED", "DELIVERY_FAILED"),
            "DELIVERY_FAILED", Set.of("IN_TRANSIT", "RETURNING"),
            "RETURNING", Set.of("RETURNED"));

    private final ShopOrderRepository shopOrders;
    private final OrderRepository orders;
    private final NotificationRepository notifications;

    public ShopOrderService(ShopOrderRepository shopOrders, OrderRepository orders,
                            NotificationRepository notifications) {
        this.shopOrders = shopOrders;
        this.orders = orders;
        this.notifications = notifications;
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.orders.read')")
    public SliceResponse<ShopOrderSummaryResponse> list(UUID shopId, String status, int limit, int offset) {
        validatePage(limit, offset);
        String normalizedStatus = normalizeStatus(status);
        List<ShopOrderSummaryResponse> rows = shopOrders.summaries(shopId, normalizedStatus, limit + 1, offset);
        boolean hasMore = rows.size() > limit;
        return new SliceResponse<>(hasMore ? rows.subList(0, limit) : rows, limit, offset, hasMore);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.orders.read')")
    public ShopOrderDetailResponse detail(UUID shopId, UUID shopOrderId) {
        return requiredDetail(shopId, shopOrderId);
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.orders.process')")
    public ShopOrderDetailResponse confirm(UUID actor, UUID shopId, UUID shopOrderId,
                                           ConfirmShopOrderRequest request) {
        ShopOrderStateRow order = requiredForUpdate(shopId, shopOrderId);
        if ("PROCESSING".equals(order.status())) return requiredDetail(shopId, shopOrderId);
        requireStatus(order, Set.of("PENDING_CONFIRMATION"), "SHOP_ORDER_NOT_CONFIRMABLE");
        String note = request == null ? null : request.sellerNote();
        shopOrders.transition(order, "PROCESSING", actor, note);
        shopOrders.synchronizeOrder(order.orderId(), actor, "Shop accepted the order");
        notifyBuyer(order, "ORDER_CONFIRMED", "Đơn hàng đã được xác nhận",
                "Shop đang chuẩn bị đơn hàng của bạn.", "PROCESSING");
        return requiredDetail(shopId, shopOrderId);
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.orders.process')")
    public ShopOrderDetailResponse readyToShip(UUID actor, UUID shopId, UUID shopOrderId) {
        ShopOrderStateRow order = requiredForUpdate(shopId, shopOrderId);
        if ("READY_TO_SHIP".equals(order.status())) return requiredDetail(shopId, shopOrderId);
        requireStatus(order, Set.of("PROCESSING"), "SHOP_ORDER_NOT_READYABLE");
        shopOrders.transition(order, "READY_TO_SHIP", actor, "Order packed and ready to ship");
        shopOrders.synchronizeOrder(order.orderId(), actor, "Shop packed the order");
        notifyBuyer(order, "ORDER_READY_TO_SHIP", "Đơn hàng đã đóng gói",
                "Đơn hàng của bạn đã sẵn sàng bàn giao cho đơn vị vận chuyển.", "READY_TO_SHIP");
        return requiredDetail(shopId, shopOrderId);
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.orders.process')")
    public ShopOrderDetailResponse cancel(UUID actor, UUID shopId, UUID shopOrderId,
                                          CancelShopOrderRequest request) {
        ShopOrderStateRow order = requiredForUpdate(shopId, shopOrderId);
        if ("CANCELLED".equals(order.status())) return requiredDetail(shopId, shopOrderId);
        requireStatus(order, Set.of("PENDING_CONFIRMATION", "PROCESSING", "READY_TO_SHIP"),
                "SHOP_ORDER_NOT_CANCELLABLE");
        List<OrderRepository.ReservationRow> reservations = orders.reservationsForShopOrderUpdate(shopOrderId);
        orders.releaseInventoryForCancellation(reservations, actor);
        String reason = request.reason().strip();
        shopOrders.transition(order, "CANCELLED", actor, reason);
        AggregateResult aggregate = shopOrders.synchronizeOrder(order.orderId(), actor, reason);
        notifyBuyer(order, "SHOP_ORDER_CANCELLED", "Một đơn hàng đã bị hủy",
                "Shop đã hủy đơn hàng. Lý do: " + reason, aggregate.status());
        return requiredDetail(shopId, shopOrderId);
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.shipping.update')")
    public ShopOrderDetailResponse dispatch(UUID actor, UUID shopId, UUID shopOrderId,
                                            DispatchShopOrderRequest request) {
        ShopOrderStateRow order = requiredForUpdate(shopId, shopOrderId);
        if ("SHIPPED".equals(order.status()) && shopOrders.shipmentForUpdate(shopOrderId).isPresent()) {
            return requiredDetail(shopId, shopOrderId);
        }
        requireStatus(order, Set.of("READY_TO_SHIP"), "SHOP_ORDER_NOT_DISPATCHABLE");
        Instant now = Instant.now();
        if (request.estimatedDeliveryAt() != null && !request.estimatedDeliveryAt().isAfter(now)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SHIPMENT_ESTIMATE_INVALID",
                    "Estimated delivery time must be in the future");
        }
        OriginConfiguration origin = shopOrders.origin(shopId, request.carrierCode());
        if (origin == null) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "SHIPPING_PROVIDER_NOT_CONFIGURED",
                    "The carrier is not enabled with an active pickup address for this shop");
        }
        ShopOrderDetailResponse detail = requiredDetail(shopId, shopOrderId);
        shopOrders.dispatch(order, origin, detail.recipient(), request.serviceCode(), request.trackingNumber(),
                request.estimatedDeliveryAt(), actor, now);
        shopOrders.synchronizeOrder(order.orderId(), actor, "Shop dispatched the order");
        notifyBuyer(order, "ORDER_SHIPPED", "Đơn hàng đang được giao",
                "Đơn hàng đã được bàn giao cho " + origin.carrierCode() + ".", "SHIPPED");
        return requiredDetail(shopId, shopOrderId);
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.shipping.update')")
    public ShopOrderDetailResponse updateShipmentStatus(UUID actor, UUID shopId, UUID shopOrderId,
                                                        UpdateShipmentStatusRequest request) {
        ShopOrderStateRow order = requiredForUpdate(shopId, shopOrderId);
        ShipmentStateRow shipment = shopOrders.shipmentForUpdate(shopOrderId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "SHIPMENT_NOT_FOUND", "Shipment not found"));
        String next = request.status().name();
        if ("COMPLETED".equals(order.status()) && "DELIVERED".equals(shipment.status())
                && "DELIVERED".equals(next)) {
            return requiredDetail(shopId, shopOrderId);
        }
        requireStatus(order, Set.of("SHIPPED"), "SHOP_ORDER_NOT_SHIPPED");
        if (shipment.status().equals(next)) return requiredDetail(shopId, shopOrderId);
        if (!SHIPMENT_TRANSITIONS.getOrDefault(shipment.status(), Set.of()).contains(next)) {
            throw new ApiException(HttpStatus.CONFLICT, "SHIPMENT_TRANSITION_INVALID",
                    "Shipment cannot transition from " + shipment.status() + " to " + next);
        }
        Instant occurredAt = request.occurredAt() == null ? Instant.now() : request.occurredAt();
        if (occurredAt.isAfter(Instant.now().plusSeconds(300))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SHIPMENT_EVENT_TIME_INVALID",
                    "Shipment event time cannot be in the future");
        }
        shopOrders.updateShipment(shipment, next, request.location(), request.description(), occurredAt);
        if ("DELIVERED".equals(next)) {
            shopOrders.transition(order, "COMPLETED", actor, "Shipment delivered");
            shopOrders.synchronizeOrder(order.orderId(), actor, "Shipment delivered");
            notifyBuyer(order, "ORDER_DELIVERED", "Đơn hàng đã giao thành công",
                    "Đơn hàng của bạn đã được giao thành công.", "COMPLETED");
        } else if ("DELIVERY_FAILED".equals(next)) {
            notifyBuyer(order, "ORDER_DELIVERY_FAILED", "Giao hàng chưa thành công",
                    "Đơn vị vận chuyển chưa thể giao đơn hàng. Shop sẽ tiếp tục xử lý.", "SHIPPED");
        }
        return requiredDetail(shopId, shopOrderId);
    }

    private ShopOrderStateRow requiredForUpdate(UUID shopId, UUID shopOrderId) {
        return shopOrders.forUpdate(shopId, shopOrderId).orElseThrow(ShopOrderService::notFound);
    }

    private ShopOrderDetailResponse requiredDetail(UUID shopId, UUID shopOrderId) {
        return shopOrders.detail(shopId, shopOrderId).orElseThrow(ShopOrderService::notFound);
    }

    private static void requireStatus(ShopOrderStateRow order, Set<String> allowed, String code) {
        if (!allowed.contains(order.status())) {
            throw new ApiException(HttpStatus.CONFLICT, code,
                    "Shop order cannot be changed from status " + order.status());
        }
    }

    private void notifyBuyer(ShopOrderStateRow order, String type, String title, String body, String status) {
        notifications.create(order.buyerId(), type, title, body, Map.of(
                "orderId", order.orderId().toString(),
                "shopOrderId", order.id().toString(),
                "shopId", order.shopId().toString(),
                "status", status));
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) return null;
        String normalized = status.strip().toUpperCase(Locale.ROOT);
        if (!SHOP_ORDER_STATUSES.contains(normalized)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SHOP_ORDER_STATUS_INVALID",
                    "Unsupported shop order status");
        }
        return normalized;
    }

    private static void validatePage(int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PAGINATION_INVALID",
                    "Limit must be 1-100 and offset must be non-negative");
        }
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "SHOP_ORDER_NOT_FOUND", "Shop order not found");
    }
}
