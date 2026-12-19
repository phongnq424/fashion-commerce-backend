package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.*;

class ShippingPricingTests {
    private ShippingPricing.Item shirts(int quantity) {
        return new ShippingPricing.Item(quantity, 300, 300, 200, 30);
    }

    @Test
    void oneTwoAndThreeShirtsShareOneParcelAndPayOneBaseFee() {
        var one = ShippingPricing.estimate("GHN", List.of(shirts(1)));
        var two = ShippingPricing.estimate("GHN", List.of(shirts(2)));
        var three = ShippingPricing.estimate("GHN", List.of(shirts(3)));
        assertThat(one.feeMinor()).isEqualTo(16_500);
        assertThat(two.feeMinor()).isEqualTo(19_000);
        assertThat(three.feeMinor()).isEqualTo(21_500);
        assertThat(three.weightGram()).isEqualTo(1_000);
        assertThat(three.heightCm()).isEqualTo(9);
        assertThat(three.feeMinor()).isLessThan(one.feeMinor() * 3);
        assertThat(ShippingPricing.estimate("GHN", List.of(shirts(1), shirts(2)))).isEqualTo(three);
    }

    @Test
    void bulkQuantitiesGrowMonotonicallyWithoutAnUnrealisticTower() {
        long previous = 0;
        for (int quantity = 1; quantity <= 99; quantity++) {
            var plan = ShippingPricing.estimate("GHN", List.of(shirts(quantity)));
            assertThat(plan.feeMinor()).as("quantity %s", quantity).isGreaterThanOrEqualTo(previous);
            assertThat(plan.feeMinor()).isEqualTo(ShippingPricing.fee(
                    plan.weightGram(), plan.lengthCm(), plan.widthCm(), plan.heightCm()));
            assertThat(plan.heightCm()).isLessThanOrEqualTo(200);
            previous = plan.feeMinor();
        }
        var bulk = ShippingPricing.estimate("GHN", List.of(shirts(99)));
        assertThat(bulk.weightGram()).isEqualTo(29_800);
        assertThat(bulk.heightCm()).isLessThan(99 * 3);
        assertThat(bulk.feeMinor()).isLessThan(99 * 16_500);
    }

    @Test
    void mixedProductsAndOrientationsUseAllUnitsWithoutDependingOnRowOrder() {
        var coat = new ShippingPricing.Item(2, 700, 100, 400, 300);
        var front = ShippingPricing.estimate("GHN", List.of(shirts(3), coat));
        assertThat(front).isEqualTo(ShippingPricing.estimate("GHN", List.of(coat, shirts(3))));
        assertThat(front.weightGram()).isEqualTo(2_400);
        assertThat(front.lengthCm()).isGreaterThanOrEqualTo(40);
    }

    @Test
    void bulkyLightParcelsUseVolumetricWeightAndAlwaysRoundItUp() {
        assertThat(ShippingPricing.fee(100, 50, 40, 30)).isEqualTo(74_000);
        assertThat(ShippingPricing.billableGrams(1, 1, 1, 6)).isEqualTo(2);
        assertThat(ShippingPricing.fee(500, 1, 1, 1)).isEqualTo(16_500);
        assertThat(ShippingPricing.fee(501, 1, 1, 1)).isEqualTo(19_000);
    }

    @Test
    void oldSkusWithoutDimensionsUseTheDocumentedClothingFallback() {
        assertThat(ShippingPricing.estimate("GHN", List.of(
                new ShippingPricing.Item(3, 300, null, null, null))))
                .isEqualTo(ShippingPricing.estimate("GHN", List.of(shirts(3))));
    }

    @Test
    void oversizedPurchasesAreRejectedRatherThanSilentlyCappedOrUndercharged() {
        assertThatThrownBy(() -> ShippingPricing.estimate("GHN", List.of(shirts(167))))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SHIPPING_PARCEL_TOO_LARGE"));
        assertThatThrownBy(() -> ShippingPricing.estimate("GHN", List.of(
                new ShippingPricing.Item(1, 300, 2001, 200, 30))))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SHIPPING_PACKAGE_INVALID"));
    }
}
