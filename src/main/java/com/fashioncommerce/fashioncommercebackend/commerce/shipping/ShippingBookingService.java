package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.OrderItemResponse;
import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.PaymentMethod;
import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.ShopOrderDetailResponse;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository;
import com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingDtos.*;
import com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingRepository.ShipmentRecord;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Shop-side delivery: quote, request a carrier booking, view status and report discrepancies.
 * The shop never sets carrier states, COD collection or reconciliation.
 *
 * <p>Duplicate protection: one shipment row per shop order (unique), a deterministic
 * client order code per booking attempt, and a PENDING/UNCERTAIN reservation committed before the
 * carrier call, so concurrent clicks and retries after timeouts can never create a second carrier order.
 */
@Service
public class ShippingBookingService {
    private final ShopOrderRepository orders;
    private final ShippingRepository shipments;
    private final TransactionTemplate transactions;
    private final Map<String, ShippingProvider> providers;

    public ShippingBookingService(ShopOrderRepository orders, ShippingRepository shipments,
                                  PlatformTransactionManager transactionManager, List<ShippingProvider> providers) {
        this.orders = orders;
        this.shipments = shipments;
        this.transactions = new TransactionTemplate(transactionManager);
        this.providers = providers.stream().collect(Collectors.toUnmodifiableMap(ShippingProvider::mode, p -> p));
    }

    public List<ShippingModeResponse> modes() {
        return List.of(
                mode("MOCK", "Phí giao hàng mô phỏng theo kiện; không phát sinh giao dịch vận chuyển thật."),
                mode("GHN_STAGING", "GHN môi trường Staging: dữ liệu giả lập, không phát sinh đơn thật."),
                mode("MANUAL", "Hãng ngoài hệ thống; chỉ vận hành nền tảng ghi nhận trạng thái."));
    }

    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.shipping.request')")
    public ShippingProvider.Quote quote(UUID shopId, UUID shopOrderId, ParcelRequest request) {
        ShopOrderDetailResponse order = detail(shopId, shopOrderId);
        requireReady(order);
        return call(() -> provider(request).quote(parcel(shopId, order, request)));
    }

    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.shipping.request')")
    public ShopOrderDetailResponse request(UUID shopId, UUID shopOrderId, ParcelRequest request) {
        ShippingProvider provider = provider(request);
        ShippingProvider.Parcel parcel = parcel(shopId, detail(shopId, shopOrderId), request);
        Reservation reservation = Objects.requireNonNull(
                transactions.execute(status -> reserve(shopId, shopOrderId, request, parcel)));
        if (reservation.confirmed()) return detail(shopId, shopOrderId);
        try {
            ShippingProvider.Booking booked = provider.book(parcel, reservation.clientOrderCode());
            transactions.executeWithoutResult(status -> {
                if (shipments.confirmBooking(reservation.id(), booked)) {
                    shipments.bookingEvent(reservation.id(), ShippingStatus.CREATED,
                            provider.mode() + " booking confirmed: " + booked.trackingNumber());
                }
            });
            return detail(shopId, shopOrderId);
        } catch (ShippingProviderException ex) {
            String state = ex.uncertain() ? "UNCERTAIN" : "FAILED";
            transactions.executeWithoutResult(status -> shipments.markBookingProblem(reservation.id(), state,
                    ex.getMessage()));
            throw new ApiException(ex.uncertain() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.UNPROCESSABLE_CONTENT,
                    ex.getMessage(), ex.uncertain()
                            ? "Carrier did not answer; retry safely reuses the same booking code"
                            : "Carrier rejected the booking; fix the parcel data and request again");
        }
    }

    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.orders.read')")
    public ShipmentStateResponse state(UUID shopId, UUID shopOrderId) {
        ShipmentRecord record = shipments.byShopOrder(shopId, shopOrderId).orElseThrow(ShippingBookingService::noShipment);
        ShippingProvider provider = providers.get(record.mode());
        return new ShipmentStateResponse(record.id(), record.shopOrderId(), record.status(), record.mode(),
                record.requestState(), record.trackingNumber(), record.lastProviderStatus(),
                record.lastProviderError(), record.bookingAttempt(), record.providerFeeMinor(),
                provider == null || provider.sandbox(), record.parcel());
    }

    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.shipping.dispute')")
    public DisputeResponse reportDispute(UUID actor, UUID shopId, UUID shopOrderId, DisputeRequest request) {
        return Objects.requireNonNull(transactions.execute(status -> {
            orders.forUpdate(shopId, shopOrderId).orElseThrow(ShippingBookingService::orderNotFound);
            ShipmentRecord record = shipments.byShopOrder(shopId, shopOrderId)
                    .orElseThrow(ShippingBookingService::noShipment);
            UUID id = shipments.insertDispute(record.id(), shopId, actor, request.reason().strip());
            return shipments.dispute(id).orElseThrow();
        }));
    }

    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.orders.read')")
    public List<DisputeResponse> disputes(UUID shopId, int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) throw new ApiException(HttpStatus.BAD_REQUEST,
                "PAGINATION_INVALID", "Limit must be 1-100 and offset must be non-negative");
        return shipments.disputes(shopId, null, limit, offset);
    }

    private Reservation reserve(UUID shopId, UUID shopOrderId, ParcelRequest request, ShippingProvider.Parcel parcel) {
        var order = orders.forUpdate(shopId, shopOrderId).orElseThrow(ShippingBookingService::orderNotFound);
        if (!"READY_TO_SHIP".equals(order.status())) throw notReady();
        String baseCode = "FC" + shopOrderId.toString().replace("-", "");
        Optional<ShipmentRecord> existing = shipments.byShopOrderForUpdate(shopOrderId);
        if (existing.isEmpty()) {
            UUID id = UUID.randomUUID();
            String code = clientOrderCode(baseCode, 1);
            shipments.insertReservation(id, shopOrderId, parcel.carrierCode(), parcel.origin(), parcel.destination(),
                    parcel.declaredShippingFeeMinor(), request.mode(), code);
            shipments.saveParcel(id, request);
            return new Reservation(id, code, false);
        }
        ShipmentRecord found = existing.get();
        boolean reopenable = "FAILED".equals(found.requestState()) || ShippingStatus.CANCELLED.equals(found.status());
        if (reopenable) {
            int attempt = found.bookingAttempt() + 1;
            if (attempt > 20) throw new ApiException(HttpStatus.CONFLICT, "SHIPMENT_ATTEMPTS_EXHAUSTED",
                    "Too many booking attempts for this order; contact platform operations");
            String code = clientOrderCode(baseCode, attempt);
            shipments.reopenForNewAttempt(found.id(), parcel.carrierCode(), parcel.origin(), parcel.destination(),
                    request.mode(), attempt, code);
            shipments.saveParcel(found.id(), request);
            shipments.bookingEvent(found.id(), ShippingStatus.REQUESTED, "Booking attempt " + attempt + " requested");
            return new Reservation(found.id(), code, false);
        }
        if (!found.mode().equals(request.mode()) || !found.carrierCode().equalsIgnoreCase(request.carrierCode())) {
            throw new ApiException(HttpStatus.CONFLICT, "SHIPMENT_ALREADY_REQUESTED",
                    "A shipment already exists for this shop order with another carrier or mode");
        }
        if (found.confirmed()) return new Reservation(found.id(), found.clientOrderCode(), true);
        if (found.parcel() != null && !found.parcel().equals(request)) {
            throw new ApiException(HttpStatus.CONFLICT, "SHIPMENT_PARCEL_LOCKED",
                    "Retry the pending request with the same parcel details");
        }
        // PENDING or UNCERTAIN: retry with the identical code so the carrier deduplicates.
        shipments.markPending(found.id());
        return new Reservation(found.id(), found.clientOrderCode(), false);
    }

    static String clientOrderCode(String base, int attempt) {
        return attempt == 1 ? base : base + "R" + attempt; // GHN limit: 50 characters
    }

    private ShippingProvider.Parcel parcel(UUID shopId, ShopOrderDetailResponse order, ParcelRequest request) {
        requireReady(order);
        if (order.shippingPlan() != null && (!order.shippingPlan().mode().equals(request.mode())
                || !order.shippingPlan().carrierCode().equalsIgnoreCase(request.carrierCode()))) {
            throw new ApiException(HttpStatus.CONFLICT, "SHIPMENT_PLAN_MISMATCH",
                    "Use the shipping mode and carrier agreed at checkout");
        }
        var origin = orders.origin(shopId, request.carrierCode());
        if (origin == null) throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT,
                "SHIPPING_PROVIDER_NOT_CONFIGURED", "Carrier is not enabled with an active pickup address for this shop");
        if ("GHN_STAGING".equals(request.mode()) && !"GHN".equalsIgnoreCase(origin.carrierCode())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "GHN_CARRIER_REQUIRED", "Select the GHN carrier for GHN Staging");
        }
        if ("MANUAL".equals(request.mode()) && (request.trackingNumber() == null || request.trackingNumber().isBlank())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TRACKING_NUMBER_REQUIRED",
                    "Manual carrier bookings need the carrier tracking number");
        }
        long cod = order.paymentMethod() == PaymentMethod.COD ? order.totalMinor() : 0;
        String content = order.items() == null ? null : order.items().stream()
                .map(OrderItemResponse::productName).filter(Objects::nonNull).limit(5)
                .collect(Collectors.joining(", "));
        return new ShippingProvider.Parcel(origin.carrierCode(), origin.snapshot(), order.recipient(),
                request.weightGram(), request.lengthCm(), request.widthCm(), request.heightCm(),
                request.ghnToDistrictId(), request.ghnToWardCode(), request.ghnToWardIdV2(),
                cod, order.shippingFeeMinor(), request.trackingNumber(), content);
    }

    private ShippingProvider provider(ParcelRequest request) {
        ShippingProvider provider = providers.get(request.mode());
        if (provider == null) throw new ApiException(HttpStatus.BAD_REQUEST,
                "SHIPPING_MODE_INVALID", "Only MOCK, MANUAL and GHN_STAGING are supported");
        if (!provider.available()) throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT,
                "GHN_STAGING_NOT_CONFIGURED", "GHN Staging token and ShopId are not configured on the server");
        return provider;
    }

    private ShippingModeResponse mode(String code, String description) {
        ShippingProvider provider = providers.get(code);
        return new ShippingModeResponse(code, provider != null && provider.available(),
                provider == null || provider.sandbox(), description);
    }

    private static <T> T call(java.util.function.Supplier<T> action) {
        try { return action.get(); }
        catch (ShippingProviderException ex) {
            throw new ApiException(ex.uncertain() ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.UNPROCESSABLE_CONTENT,
                    ex.getMessage(), "Carrier quote failed");
        }
    }

    private ShopOrderDetailResponse detail(UUID shopId, UUID shopOrderId) {
        return orders.detail(shopId, shopOrderId).orElseThrow(ShippingBookingService::orderNotFound);
    }

    private static void requireReady(ShopOrderDetailResponse order) {
        if (!"READY_TO_SHIP".equals(order.status())) throw notReady();
    }

    private static ApiException notReady() {
        return new ApiException(HttpStatus.CONFLICT, "SHOP_ORDER_NOT_READY",
                "Pack the order (READY_TO_SHIP) before requesting shipping");
    }

    private static ApiException orderNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "SHOP_ORDER_NOT_FOUND", "Order not found");
    }

    private static ApiException noShipment() {
        return new ApiException(HttpStatus.NOT_FOUND, "SHIPMENT_NOT_FOUND", "Shipment not found");
    }

    private record Reservation(UUID id, String clientOrderCode, boolean confirmed) { }
}
