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

import java.util.*;

@Service
public class ShopOrderService {
    private static final Set<String> SHOP_ORDER_STATUSES = Set.of(
            "PENDING_PAYMENT", "PENDING_CONFIRMATION", "PROCESSING", "READY_TO_SHIP",
            "SHIPPED", "DELIVERED", "COMPLETED", "CANCELLED", "RETURNED");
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
        requirePayment(order.orderId());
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
        requirePayment(order.orderId());
        if ("READY_TO_SHIP".equals(order.status())) return requiredDetail(shopId, shopOrderId);
        requireStatus(order, Set.of("PROCESSING"), "SHOP_ORDER_NOT_READYABLE");
        shopOrders.transition(order, "READY_TO_SHIP", actor, "Order packed and ready to ship");
        shopOrders.synchronizeOrder(order.orderId(), actor, "Shop packed the order");
        notifyBuyer(order, "ORDER_READY_TO_SHIP", "Đơn hàng đã đóng gói",
                "Đơn hàng của bạn đã sẵn sàng bàn giao cho đơn vị vận chuyển.", "READY_TO_SHIP");
        // Carrier handover, delivery and COD are driven by carrier events (see commerce.shipping).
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
        if (shopOrders.hasActiveShipment(shopOrderId)) {
            throw new ApiException(HttpStatus.CONFLICT, "SHOP_ORDER_NOT_CANCELLABLE",
                    "The order has a confirmed carrier booking and can no longer be cancelled");
        }
        List<OrderRepository.ReservationRow> reservations = orders.reservationsForShopOrderUpdate(shopOrderId);
        orders.releaseInventoryForCancellation(reservations, actor);
        String reason = request.reason().strip();
        shopOrders.transition(order, "CANCELLED", actor, reason);
        orders.recordPrepaidCancellation(order.orderId(), shopOrderId);
        AggregateResult aggregate = shopOrders.synchronizeOrder(order.orderId(), actor, reason);
        notifyBuyer(order, "SHOP_ORDER_CANCELLED", "Một đơn hàng đã bị hủy",
                "Shop đã hủy đơn hàng. Lý do: " + reason, aggregate.status());
        return requiredDetail(shopId, shopOrderId);
    }

    private ShopOrderStateRow requiredForUpdate(UUID shopId, UUID shopOrderId) {
        return shopOrders.forUpdate(shopId, shopOrderId).orElseThrow(ShopOrderService::notFound);
    }

    private void requirePayment(UUID orderId) {
        if (orders.paymentBlocksShop(orderId)) throw new ApiException(HttpStatus.CONFLICT,
                "ORDER_PAYMENT_REQUIRED", "Wait for verified payment before confirming or preparing this order");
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
