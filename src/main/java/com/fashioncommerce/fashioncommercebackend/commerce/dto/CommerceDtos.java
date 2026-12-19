package com.fashioncommerce.fashioncommercebackend.commerce.dto;

import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CommerceDtos {
    private CommerceDtos() { }

    public record AddCartItemRequest(
            @NotNull @PositiveOrZero Long expectedVersion,
            @NotNull UUID variantId,
            @Min(1) @Max(99) int quantity) { }

    public record UpdateCartItemRequest(
            @NotNull @PositiveOrZero Long expectedVersion,
            @Min(1) @Max(99) int quantity,
            boolean selected) { }

    public record UpdateCartSelectionRequest(
            @NotNull @PositiveOrZero Long expectedVersion,
            @NotEmpty @Size(max = 100) List<@NotNull UUID> itemIds,
            boolean selected) { }

    public enum CartAvailability { AVAILABLE, OUT_OF_STOCK, INSUFFICIENT_STOCK, UNAVAILABLE }

    public record CartItemResponse(
            UUID id, UUID variantId, UUID productId, String productName, String productSlug,
            String sellerSku, Map<String, String> options, String imageKey, String imageUrl,
            long unitPriceMinor, Long compareAtPriceMinor, int quantity, boolean selected,
            int availableQuantity, CartAvailability availability) { }

    public record CartShopResponse(
            UUID shopId, String shopName, String shopSlug, long defaultShippingFeeMinor,
            List<CartItemResponse> items) { }

    public record CartResponse(
            UUID id, long version, int distinctItemCount, int totalQuantity,
            int selectedItemCount, long selectedItemsSubtotalMinor,
            List<CartShopResponse> shops, Instant updatedAt) { }

    public record CheckoutPreviewRequest(
            @NotNull @PositiveOrZero Long expectedCartVersion,
            @NotNull UUID addressId,
            @Size(max = 100) Map<@NotNull UUID, @PositiveOrZero Long> expectedUnitPrices,
            @Size(max = 100) List<@NotBlank @Size(max = 60)
                    @Pattern(regexp = "[A-Za-z0-9_-]+") String> voucherCodes) { }

    public record RecipientSnapshot(
            String recipientName, String recipientPhone, String addressLine1, String addressLine2,
            String ward, String district, String province, String provinceCode,
            String postalCode, String countryCode) { }

    public enum CheckoutIssueCode { PRODUCT_UNAVAILABLE, OUT_OF_STOCK, INSUFFICIENT_STOCK, PRICE_CHANGED }

    public record CheckoutIssue(
            UUID cartItemId, UUID variantId, CheckoutIssueCode code, String message,
            Long expectedUnitPriceMinor, long currentUnitPriceMinor, int requestedQuantity,
            int availableQuantity) { }

    public record CheckoutItemSnapshot(
            UUID cartItemId, UUID variantId, UUID productId, String productName,
            String sellerSku, Map<String, String> options, String imageKey, String imageUrl,
            long unitPriceMinor, int quantity, long lineSubtotalMinor) { }

    public record ShippingPlan(String mode, String carrierCode, int weightGram,
                               int lengthCm, int widthCm, int heightCm, long feeMinor) { }

    public record CheckoutShopSnapshot(
            UUID shopId, String shopName, String shopSlug, long itemsSubtotalMinor,
            long shippingFeeMinor, long discountMinor, long totalMinor,
            List<CheckoutItemSnapshot> items, ShippingPlan shippingPlan) {
        public CheckoutShopSnapshot(UUID shopId, String shopName, String shopSlug, long itemsSubtotalMinor,
                                    long shippingFeeMinor, long discountMinor, long totalMinor,
                                    List<CheckoutItemSnapshot> items) {
            this(shopId, shopName, shopSlug, itemsSubtotalMinor, shippingFeeMinor, discountMinor, totalMinor, items, null);
        }
    }

    public record AppliedVoucherSnapshot(
            UUID voucherId, UUID shopId, String code, String name,
            String appliesTo, long discountMinor) { }

    public record CheckoutPreviewResponse(
            UUID snapshotId, boolean readyForOrder, long cartVersion, String currency,
            RecipientSnapshot recipient, List<CheckoutShopSnapshot> shops,
            long itemsSubtotalMinor, long shippingFeeMinor, long discountTotalMinor,
            long grandTotalMinor, List<AppliedVoucherSnapshot> appliedVouchers,
            List<CheckoutIssue> issues, Instant expiresAt) { }

    public enum PaymentMethod { COD, MOMO, ZALOPAY, VNPAY, VIETQR }

    public enum PaymentMethodStatus {
        AVAILABLE, NOT_CONFIGURED, NOT_IMPLEMENTED, TEMPORARILY_UNAVAILABLE, AMOUNT_NOT_SUPPORTED
    }

    public record PaymentMethodResponse(
            PaymentMethod code, String displayName, String provider,
            boolean configured, boolean available, PaymentMethodStatus status,
            String unavailableReason) { }

    public record PlaceOrderRequest(
            @NotNull UUID checkoutSnapshotId,
            @NotNull PaymentMethod paymentMethod,
            @Size(max = 500) String buyerNote,
            @Size(max = 1000) String returnUrl) { }

    public record CancelOrderRequest(@Size(max = 500) String reason) { }

    public record PaymentResponse(
            UUID id, UUID orderId, String merchantReference, PaymentMethod method,
            String provider, long amountMinor, String currency, String status,
            String checkoutUrl, Instant expiresAt, Instant paidAt, Instant createdAt) { }

    public record OrderItemResponse(
            UUID id, UUID productId, UUID variantId, String sellerSku,
            String productName, Map<String, String> options, long unitPriceMinor,
            int quantity, long discountMinor, long lineTotalMinor, String imageUrl) { }

    /**
     * returnDeadlineAt: hạn trả hàng đã chốt lúc giao (null nếu chưa giao hoặc người mua đã xác nhận nhận hàng).
     * returnable: người mua còn tạo được yêu cầu trả hàng ngay lúc này (còn hạn và còn sản phẩm chưa trả).
     */
    public record ActiveReturnResponse(UUID id, String status) { }

    public record ShopOrderResponse(
            UUID id, UUID shopId, String shopOrderNumber, String status,
            long itemsSubtotalMinor, long shippingFeeMinor, long discountTotalMinor,
            long totalMinor, List<OrderItemResponse> items, ShipmentResponse shipment,
            Instant returnDeadlineAt, boolean returnable,
            boolean receiptConfirmable, ActiveReturnResponse activeReturn) { }

    public record OrderResponse(
            UUID id, String orderNumber, String status, String currency,
            PaymentMethod paymentMethod, RecipientSnapshot recipient,
            long itemsSubtotalMinor, long shippingFeeMinor, long discountTotalMinor,
            long grandTotalMinor, String buyerNote, Instant placedAt, Instant paidAt,
            Instant completedAt, Instant cancelledAt, List<ShopOrderResponse> shops,
            List<AppliedVoucherSnapshot> appliedVouchers, PaymentResponse payment,
            boolean cancellable) { }

    public record OrderSummaryResponse(
            UUID id, String orderNumber, String status, PaymentMethod paymentMethod,
            long grandTotalMinor, String currency, int shopCount, int itemCount,
            String paymentStatus, Instant placedAt, boolean cancellable) { }

    public record ShopOrderSummaryResponse(
            UUID id, UUID orderId, String orderNumber, String shopOrderNumber,
            String status, PaymentMethod paymentMethod, String currency,
            long totalMinor, int itemCount, Instant placedAt, Instant updatedAt) { }

    public record ShipmentEventResponse(
            UUID id, String status, String location, String description,
            Instant occurredAt, Instant createdAt) { }

    public record ShipmentResponse(
            UUID id, String carrierCode, String serviceCode, String trackingNumber,
            Map<String, Object> origin, RecipientSnapshot destination,
            long shippingFeeMinor, String status, Instant shippedAt,
            Instant estimatedDeliveryAt, Instant deliveredAt,
            Instant createdAt, Instant updatedAt, List<ShipmentEventResponse> events) { }

    public record ShopOrderDetailResponse(
            UUID id, UUID orderId, String orderNumber, UUID shopId,
            String shopOrderNumber, String status, UUID buyerId,
            PaymentMethod paymentMethod, String currency, RecipientSnapshot recipient,
            long itemsSubtotalMinor, long shippingFeeMinor, long discountTotalMinor,
            long totalMinor, String buyerNote, String sellerNote,
            Instant placedAt, Instant confirmedAt, Instant cancelledAt,
            Instant completedAt, List<OrderItemResponse> items, ShipmentResponse shipment, ShippingPlan shippingPlan) {
        public ShopOrderDetailResponse(UUID id, UUID orderId, String orderNumber, UUID shopId,
                String shopOrderNumber, String status, UUID buyerId, PaymentMethod paymentMethod,
                String currency, RecipientSnapshot recipient, long itemsSubtotalMinor, long shippingFeeMinor,
                long discountTotalMinor, long totalMinor, String buyerNote, String sellerNote,
                Instant placedAt, Instant confirmedAt, Instant cancelledAt, Instant completedAt,
                List<OrderItemResponse> items, ShipmentResponse shipment) {
            this(id, orderId, orderNumber, shopId, shopOrderNumber, status, buyerId, paymentMethod, currency,
                    recipient, itemsSubtotalMinor, shippingFeeMinor, discountTotalMinor, totalMinor, buyerNote,
                    sellerNote, placedAt, confirmedAt, cancelledAt, completedAt, items, shipment, null);
        }
    }

    public record ConfirmShopOrderRequest(@Size(max = 500) String sellerNote) { }

    public record CancelShopOrderRequest(
            @NotBlank @Size(max = 500) String reason) { }

    public record CreateAddressRequest(
            @NotBlank @Size(max = 120) String recipientName,
            @NotBlank @Size(max = 24) String recipientPhone,
            @NotBlank @Size(max = 255) String addressLine1,
            @Size(max = 255) String addressLine2,
            @Size(max = 120) String ward,
            @Size(max = 120) String district,
            @NotBlank @Size(max = 120) String province,
            @Size(max = 20) String provinceCode,
            @Size(max = 20) String postalCode,
            @NotBlank @Pattern(regexp = "[A-Z]{2}") String countryCode,
            boolean defaultAddress) { }

    public record UpdateAddressRequest(
            @NotBlank @Size(max = 120) String recipientName,
            @NotBlank @Size(max = 24) String recipientPhone,
            @NotBlank @Size(max = 255) String addressLine1,
            @Size(max = 255) String addressLine2,
            @Size(max = 120) String ward,
            @Size(max = 120) String district,
            @NotBlank @Size(max = 120) String province,
            @Size(max = 20) String provinceCode,
            @Size(max = 20) String postalCode,
            @NotBlank @Pattern(regexp = "[A-Z]{2}") String countryCode,
            boolean defaultAddress) { }

    public record AddressResponse(
            UUID id, String recipientName, String recipientPhone, String addressLine1,
            String addressLine2, String ward, String district, String province,
            String provinceCode, String postalCode, String countryCode,
            boolean defaultAddress, Instant createdAt, Instant updatedAt) { }
}
