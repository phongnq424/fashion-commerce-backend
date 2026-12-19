package com.fashioncommerce.fashioncommercebackend.commerce.voucher;

import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.CheckoutItemSnapshot;
import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.CheckoutShopSnapshot;
import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.ShippingPlan;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.AppliesTo;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.CreateVoucherRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.DiscountType;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherRepository.VoucherRow;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class VoucherServiceTests {
    private final VoucherRepository repository = mock(VoucherRepository.class);
    private final UUID buyerId = UUID.randomUUID();
    private final UUID shopId = UUID.randomUUID();
    private VoucherService service;

    @BeforeEach
    void setUp() {
        reset(repository);
        service = new VoucherService(repository);
    }

    @Test
    void percentVoucherIsCappedAndAppliedToShopTotal() {
        CheckoutShopSnapshot shop = shop(500_000, 30_000);
        VoucherRow voucher = voucher("SAVE20", AppliesTo.ORDER, DiscountType.PERCENT,
                2_000, null, 60_000L, 0);
        when(repository.byCodes(buyerId, List.of("SAVE20"), false)).thenReturn(List.of(voucher));

        VoucherService.VoucherQuote quote = service.quote(buyerId, List.of(shop), List.of("save20"));

        assertThat(quote.discountTotalMinor()).isEqualTo(60_000);
        assertThat(quote.shops().getFirst().discountMinor()).isEqualTo(60_000);
        assertThat(quote.shops().getFirst().totalMinor()).isEqualTo(470_000);
        assertThat(quote.applied()).singleElement().satisfies(value -> {
            assertThat(value.code()).isEqualTo("SAVE20");
            assertThat(value.appliesTo()).isEqualTo("ORDER");
        });
    }

    @Test
    void onlyOneVoucherCanBeAppliedPerShop() {
        CheckoutShopSnapshot shop = shop(500_000, 30_000);
        VoucherRow first = voucher("FIRST", AppliesTo.ORDER, DiscountType.FIXED,
                null, 20_000L, null, 0);
        VoucherRow second = voucher("SECOND", AppliesTo.SHIPPING, DiscountType.FIXED,
                null, 10_000L, null, 0);
        when(repository.byCodes(eq(buyerId), any(), eq(false))).thenReturn(List.of(first, second));

        assertThatThrownBy(() -> service.quote(buyerId, List.of(shop), List.of("FIRST", "SECOND")))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("VOUCHER_SHOP_LIMIT"));
    }

    @Test
    void buyerUsageLimitIsEnforced() {
        CheckoutShopSnapshot shop = shop(500_000, 30_000);
        VoucherRow voucher = voucher("ONCE", AppliesTo.ORDER, DiscountType.FIXED,
                null, 20_000L, null, 1);
        when(repository.byCodes(buyerId, List.of("ONCE"), false)).thenReturn(List.of(voucher));

        assertThatThrownBy(() -> service.quote(buyerId, List.of(shop), List.of("ONCE")))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("VOUCHER_UNAVAILABLE"));
    }

    @Test
    void invalidPercentDefinitionIsRejectedBeforeInsert() {
        Instant now = Instant.now();
        CreateVoucherRequest request = new CreateVoucherRequest("BAD", "Bad", null, AppliesTo.ORDER,
                DiscountType.PERCENT, 12_000, null, null, 0L, 10, 1,
                now, now.plusSeconds(3600), true);

        assertThatThrownBy(() -> service.create(UUID.randomUUID(), shopId, request))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("VOUCHER_DISCOUNT_INVALID"));
        verify(repository, never()).create(any(), any(), any());
    }

    @Test
    void shippingVoucherAndPlacementValidationPreserveTheAgreedParcel() {
        var base = shop(159_000, 19_000);
        var plan = new ShippingPlan("MOCK", "GHN", 700, 30, 20, 6, 19_000);
        var quoted = new CheckoutShopSnapshot(base.shopId(), base.shopName(), base.shopSlug(),
                base.itemsSubtotalMinor(), base.shippingFeeMinor(), 0, base.totalMinor(), base.items(), plan);
        var voucher = voucher("SHIP5", AppliesTo.SHIPPING, DiscountType.FIXED, null, 5_000L, null, 0);
        when(repository.byCodes(buyerId, List.of("SHIP5"), false)).thenReturn(List.of(voucher));
        when(repository.byCodes(buyerId, List.of("SHIP5"), true)).thenReturn(List.of(voucher));
        var quote = service.quote(buyerId, List.of(quoted), List.of("SHIP5"));
        assertThat(quote.shops().getFirst().shippingPlan()).isEqualTo(plan);
        assertThat(quote.shops().getFirst().totalMinor()).isEqualTo(173_000);
        assertThat(service.validateForPlacement(buyerId, quote.shops(), quote.applied()).shops())
                .isEqualTo(quote.shops());
    }

    private CheckoutShopSnapshot shop(long subtotal, long shipping) {
        CheckoutItemSnapshot item = new CheckoutItemSnapshot(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "Product", "SKU", Map.of(), null, null, subtotal, 1, subtotal);
        return new CheckoutShopSnapshot(shopId, "Shop", "shop", subtotal, shipping, 0,
                subtotal + shipping, List.of(item));
    }

    private VoucherRow voucher(String code, AppliesTo appliesTo, DiscountType type, Integer rate, Long amount,
            Long cap, int buyerUses) {
        Instant now = Instant.now();
        return new VoucherRow(UUID.randomUUID(), shopId, code, code, null, appliesTo, type, rate, amount, cap,
                0, 100, 0, 1, now.minusSeconds(60), now.plusSeconds(3600), true, 0, now, now, buyerUses);
    }
}
