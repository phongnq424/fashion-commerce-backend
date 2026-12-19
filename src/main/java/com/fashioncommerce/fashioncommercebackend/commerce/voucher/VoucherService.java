package com.fashioncommerce.fashioncommercebackend.commerce.voucher;

import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.AppliedVoucherSnapshot;
import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.CheckoutShopSnapshot;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.AvailableVoucherResponse;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.ChangeVoucherStatusRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.CreateVoucherRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.DiscountType;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.UpdateVoucherRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.VoucherResponse;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherRepository.VoucherRow;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class VoucherService {
    private final VoucherRepository vouchers;

    public VoucherService(VoucherRepository vouchers) {
        this.vouchers = vouchers;
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.voucher.manage')")
    public VoucherResponse create(UUID actorId, UUID shopId, CreateVoucherRequest request) {
        validateDefinition(request.discountType(), request.discountRateBp(), request.discountAmountMinor(),
                request.maxDiscountMinor(), request.startsAt(), request.endsAt());
        UUID id = vouchers.create(shopId, actorId, request);
        return detail(shopId, id);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.voucher.manage')")
    public SliceResponse<VoucherResponse> list(UUID shopId, int limit, int offset) {
        validatePage(limit, offset);
        List<VoucherResponse> rows = vouchers.list(shopId, limit + 1, offset);
        boolean more = rows.size() > limit;
        return new SliceResponse<>(more ? rows.subList(0, limit) : rows, limit, offset, more);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.voucher.manage')")
    public VoucherResponse detail(UUID shopId, UUID voucherId) {
        return vouchers.detail(shopId, voucherId).orElseThrow(VoucherService::notFound);
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.voucher.manage')")
    public VoucherResponse update(UUID actorId, UUID shopId, UUID voucherId, UpdateVoucherRequest request) {
        VoucherResponse current = detail(shopId, voucherId);
        validateDefinition(request.discountType(), request.discountRateBp(), request.discountAmountMinor(),
                request.maxDiscountMinor(), request.startsAt(), request.endsAt());
        if (request.usageLimit() < current.usedCount()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "VOUCHER_USAGE_LIMIT_INVALID",
                    "Usage limit cannot be lower than used count");
        }
        if (!vouchers.update(shopId, voucherId, actorId, request)) throw versionConflict();
        return detail(shopId, voucherId);
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.voucher.manage')")
    public VoucherResponse changeStatus(UUID actorId, UUID shopId, UUID voucherId,
            ChangeVoucherStatusRequest request, boolean active) {
        VoucherResponse current = detail(shopId, voucherId);
        if (current.active() == active) return current;
        if (!vouchers.changeStatus(shopId, voucherId, actorId, request.expectedVersion(), active, request.note())) {
            throw versionConflict();
        }
        return detail(shopId, voucherId);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'voucher.redeem_own', #buyerId)")
    public List<AvailableVoucherResponse> available(UUID buyerId, UUID shopId, long subtotal, long shippingFee) {
        if (subtotal < 0 || shippingFee < 0) throw badRequest("VOUCHER_AMOUNT_INVALID", "Amounts must be non-negative");
        Instant now = Instant.now();
        return vouchers.available(buyerId, shopId, now).stream()
                .filter(v -> v.buyerUses() < v.perUserLimit() && subtotal >= v.minSpendMinor())
                .map(v -> new AvailableVoucherResponse(v.id(), v.shopId(), v.code(), v.name(), v.description(),
                        v.appliesTo(), v.discountType(), v.discountRateBp(), v.discountAmountMinor(),
                        v.maxDiscountMinor(), v.minSpendMinor(), v.usageLimit() - v.usedCount(),
                        v.perUserLimit() - v.buyerUses(), discount(v, subtotal, shippingFee),
                        v.startsAt(), v.endsAt()))
                .filter(v -> v.estimatedDiscountMinor() > 0)
                .toList();
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'voucher.redeem_own', #buyerId)")
    public VoucherQuote quote(UUID buyerId, List<CheckoutShopSnapshot> shops, List<String> requestedCodes) {
        return quote(buyerId, shops, requestedCodes, false);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'voucher.redeem_own', #buyerId)")
    public VoucherQuote validateForPlacement(UUID buyerId, List<CheckoutShopSnapshot> quotedShops,
            List<AppliedVoucherSnapshot> quotedVouchers) {
        List<CheckoutShopSnapshot> baseShops = quotedShops.stream().map(shop -> new CheckoutShopSnapshot(
                shop.shopId(), shop.shopName(), shop.shopSlug(), shop.itemsSubtotalMinor(),
                shop.shippingFeeMinor(), 0, Math.addExact(shop.itemsSubtotalMinor(), shop.shippingFeeMinor()),
                shop.items(), shop.shippingPlan())).toList();
        VoucherQuote current = quote(buyerId, baseShops,
                quotedVouchers.stream().map(AppliedVoucherSnapshot::code).toList(), true);
        if (!current.applied().equals(quotedVouchers) || !current.shops().equals(quotedShops)) {
            throw new ApiException(HttpStatus.CONFLICT, "VOUCHER_CHANGED",
                    "Voucher availability or discount changed; create a new checkout preview");
        }
        return current;
    }

    public void redeem(UUID buyerId, UUID orderId, Map<UUID, UUID> shopOrderIds,
            List<AppliedVoucherSnapshot> applied) {
        vouchers.redeem(buyerId, orderId, shopOrderIds, applied);
    }

    private VoucherQuote quote(UUID buyerId, List<CheckoutShopSnapshot> shops, List<String> requestedCodes,
            boolean lock) {
        List<String> codes = normalizeCodes(requestedCodes);
        if (codes.isEmpty()) return new VoucherQuote(shops, List.of(), 0);
        List<VoucherRow> rows = vouchers.byCodes(buyerId, codes, lock);
        if (rows.size() != codes.size()) throw new ApiException(HttpStatus.NOT_FOUND, "VOUCHER_NOT_FOUND",
                "One or more voucher codes do not exist");

        Map<UUID, CheckoutShopSnapshot> shopsById = shops.stream()
                .collect(Collectors.toMap(CheckoutShopSnapshot::shopId, Function.identity(), (a, b) -> a,
                        LinkedHashMap::new));
        Set<UUID> usedShops = new HashSet<>();
        Map<UUID, Long> discountByShop = new HashMap<>();
        List<AppliedVoucherSnapshot> applied = new ArrayList<>();
        Instant now = Instant.now();
        Map<String, VoucherRow> byCode = rows.stream().collect(Collectors.toMap(VoucherRow::code, Function.identity()));
        for (String code : codes) {
            VoucherRow voucher = byCode.get(code);
            CheckoutShopSnapshot shop = shopsById.get(voucher.shopId());
            validateEligible(voucher, shop, now);
            if (!usedShops.add(voucher.shopId())) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "VOUCHER_SHOP_LIMIT",
                        "Only one voucher can be used per shop");
            }
            long value = discount(voucher, shop.itemsSubtotalMinor(), shop.shippingFeeMinor());
            if (value <= 0) throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "VOUCHER_NO_DISCOUNT",
                    "Voucher does not produce a discount for this checkout");
            discountByShop.put(voucher.shopId(), value);
            applied.add(new AppliedVoucherSnapshot(voucher.id(), voucher.shopId(), voucher.code(), voucher.name(),
                    voucher.appliesTo().name(), value));
        }

        List<CheckoutShopSnapshot> discounted = shops.stream().map(shop -> {
            long value = discountByShop.getOrDefault(shop.shopId(), 0L);
            long total = Math.subtractExact(Math.addExact(shop.itemsSubtotalMinor(), shop.shippingFeeMinor()), value);
            return new CheckoutShopSnapshot(shop.shopId(), shop.shopName(), shop.shopSlug(),
                    shop.itemsSubtotalMinor(), shop.shippingFeeMinor(), value, total, shop.items(), shop.shippingPlan());
        }).toList();
        long totalDiscount = applied.stream().mapToLong(AppliedVoucherSnapshot::discountMinor).sum();
        return new VoucherQuote(discounted, List.copyOf(applied), totalDiscount);
    }

    private static void validateEligible(VoucherRow voucher, CheckoutShopSnapshot shop, Instant now) {
        if (shop == null) throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "VOUCHER_SHOP_NOT_IN_CHECKOUT",
                "Voucher shop is not present in this checkout");
        if (!voucher.active()) throw unavailable("Voucher is inactive");
        if (now.isBefore(voucher.startsAt())) throw unavailable("Voucher has not started");
        if (!now.isBefore(voucher.endsAt())) throw unavailable("Voucher has expired");
        if (voucher.usedCount() >= voucher.usageLimit()) throw unavailable("Voucher usage limit was reached");
        if (voucher.buyerUses() >= voucher.perUserLimit()) throw unavailable("Buyer voucher limit was reached");
        if (shop.itemsSubtotalMinor() < voucher.minSpendMinor()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "VOUCHER_MIN_SPEND_NOT_MET",
                    "Checkout does not meet voucher minimum spend");
        }
    }

    private static long discount(VoucherRow voucher, long subtotal, long shippingFee) {
        long base = voucher.appliesTo() == VoucherDtos.AppliesTo.ORDER ? subtotal : shippingFee;
        if (base <= 0) return 0;
        long value = voucher.discountType() == DiscountType.PERCENT
                ? Math.multiplyExact(base, voucher.discountRateBp()) / 10_000L
                : voucher.discountAmountMinor();
        if (voucher.maxDiscountMinor() != null) value = Math.min(value, voucher.maxDiscountMinor());
        return Math.min(base, value);
    }

    private static List<String> normalizeCodes(List<String> values) {
        if (values == null || values.isEmpty()) return List.of();
        LinkedHashSet<String> codes = new LinkedHashSet<>();
        for (String value : values) {
            String code = value.strip().toUpperCase(Locale.ROOT);
            if (!codes.add(code)) throw badRequest("VOUCHER_CODE_DUPLICATED", "Voucher codes must be unique");
        }
        return List.copyOf(codes);
    }

    private static void validateDefinition(DiscountType type, Integer rate, Long amount, Long cap,
            Instant startsAt, Instant endsAt) {
        if (!endsAt.isAfter(startsAt)) throw badRequest("VOUCHER_WINDOW_INVALID", "Voucher end must follow start");
        if (type == DiscountType.PERCENT && (rate == null || rate < 1 || rate > 10_000 || amount != null)) {
            throw badRequest("VOUCHER_DISCOUNT_INVALID", "Percent voucher requires rate 1-10000 and no fixed amount");
        }
        if (type == DiscountType.FIXED && (amount == null || amount <= 0 || rate != null)) {
            throw badRequest("VOUCHER_DISCOUNT_INVALID", "Fixed voucher requires a positive amount and no rate");
        }
        if (cap != null && cap <= 0) throw badRequest("VOUCHER_DISCOUNT_INVALID", "Discount cap must be positive");
    }

    private static void validatePage(int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) throw badRequest("PAGINATION_INVALID", "Invalid pagination");
    }

    private static ApiException unavailable(String message) {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "VOUCHER_UNAVAILABLE", message);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "VOUCHER_NOT_FOUND", "Voucher not found");
    }

    private static ApiException versionConflict() {
        return new ApiException(HttpStatus.CONFLICT, "VOUCHER_VERSION_CONFLICT", "Voucher changed; reload and retry");
    }

    private static ApiException badRequest(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    public record VoucherQuote(List<CheckoutShopSnapshot> shops, List<AppliedVoucherSnapshot> applied,
                               long discountTotalMinor) {
    }
}
