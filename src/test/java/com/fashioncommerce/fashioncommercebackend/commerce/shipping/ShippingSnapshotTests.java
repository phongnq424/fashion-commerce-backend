package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.CheckoutShopSnapshot;
import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.ShippingPlan;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ShippingSnapshotTests {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void quoteAndPackageSurviveTheJsonUsedForCheckoutPersistence() {
        var plan = ShippingPricing.estimate("GHN", List.of(new ShippingPricing.Item(3, 300, 300, 200, 30)));
        var shop = new CheckoutShopSnapshot(UUID.randomUUID(), "Shop", "shop", 300_000,
                plan.feeMinor(), 0, 300_000 + plan.feeMinor(), List.of(), plan);
        assertThat(mapper.readValue(mapper.writeValueAsString(shop), CheckoutShopSnapshot.class)).isEqualTo(shop);
        assertThat(mapper.readValue(mapper.writeValueAsString(plan), ShippingPlan.class)).isEqualTo(plan);
    }

    @Test
    void oldCheckoutJsonWithoutAPackageRemainsReadableWithoutChangingAmounts() {
        var old = new CheckoutShopSnapshot(UUID.randomUUID(), "Shop", "shop", 159_000, 30_000, 0, 189_000, List.of());
        String json = mapper.writeValueAsString(old).replace(",\"shippingPlan\":null", "");
        var restored = mapper.readValue(json, CheckoutShopSnapshot.class);
        assertThat(restored.shippingPlan()).isNull();
        assertThat(restored.totalMinor()).isEqualTo(189_000);
    }
}
