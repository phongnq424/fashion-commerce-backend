package com.fashioncommerce.fashioncommercebackend.contracts;

import com.fashioncommerce.fashioncommercebackend.common.asset.AssetUrlResolver;
import com.fashioncommerce.fashioncommercebackend.product.dto.ProductDtos.UpdateProductRequest;
import com.fashioncommerce.fashioncommercebackend.product.repository.ProductRepository;
import com.fashioncommerce.fashioncommercebackend.shop.dto.ShopDtos;
import com.fashioncommerce.fashioncommercebackend.shop.repository.ShopRepository;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

import java.util.*;

import static org.assertj.core.api.Assertions.*;

class FrontendBackendContractTests {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void productPatchClearsExplicitNullButPreservesOmittedColumns() {
        var request = mapper.readValue("{\"expectedVersion\":3,\"material\":null,\"brandId\":null}", UpdateProductRequest.class);
        assertThat(request.supplied("material")).isTrue();
        assertThat(request.supplied("description")).isFalse();
        assertThat(request.empty()).isFalse();
        RecordingJdbc jdbc = new RecordingJdbc();
        var repository = new ProductRepository(jdbc, mapper, new AssetUrlResolver(""));

        assertThat(repository.update(UUID.randomUUID(), request)).isTrue();

        assertThat(jdbc.sql.getFirst()).contains("material=?", "brand_id=?").doesNotContain("description=");
        assertThat(Arrays.asList(jdbc.arguments.getFirst())).containsNull();
    }

    @Test
    void requiredFieldsCannotBeClearedByPatch() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var product = mapper.readValue("{\"expectedVersion\":3,\"name\":null}", UpdateProductRequest.class);
            var shop = mapper.readValue("{\"name\":null}", ShopDtos.UpdateRequest.class);
            assertThat(factory.getValidator().validate(product)).isNotEmpty();
            assertThat(factory.getValidator().validate(shop)).isNotEmpty();
        }
    }

    @Test
    void shopPatchClearsMediaWithoutChangingUnspecifiedContactDetails() {
        var request = mapper.readValue("{\"logoKey\":null,\"description\":null}", ShopDtos.UpdateRequest.class);
        RecordingJdbc jdbc = new RecordingJdbc();
        new ShopRepository(jdbc, mapper, new AssetUrlResolver("")).update(UUID.randomUUID(), request);
        assertThat(jdbc.sql).singleElement().asString().contains("logo_key=?", "description=?")
                .doesNotContain("contact_email=", "pickup_address=");
    }

    @Test
    void legacyOnboardingAddressUsesTheSameFieldsAsTheShopEditor() {
        var address = ShopDtos.canonicalPickupAddress(Map.of("addressDetail", "12 Main St",
                "provinceName", "HCM", "wardName", "Ward 1", "contactName", "Shop"));
        assertThat(address).containsEntry("addressLine1", "12 Main St").containsEntry("province", "HCM")
                .containsEntry("ward", "Ward 1").containsEntry("countryCode", "VN")
                .doesNotContainKeys("addressDetail", "provinceName", "wardName");
    }

    @Test
    void updatingPickupAddressAlsoUpdatesConfiguredDispatchOrigins() {
        var request = mapper.readValue("""
                {"pickupAddress":{"contactName":"Shop","contactPhone":"0901234567",
                "addressLine1":"New address","province":"HCM","ward":"Ward 2","countryCode":"VN"}}
                """, ShopDtos.UpdateRequest.class);
        RecordingJdbc jdbc = new RecordingJdbc();
        new ShopRepository(jdbc, mapper, new AssetUrlResolver("")).update(UUID.randomUUID(), request);
        assertThat(jdbc.sql).hasSize(2);
        assertThat(jdbc.sql.get(1)).contains("update shop_pickup_addresses", "shop_shipping_configs");
        assertThat(Arrays.asList(jdbc.arguments.get(1))).contains("New address", "HCM", "Ward 2");
    }

    private static final class RecordingJdbc extends JdbcTemplate {
        final List<String> sql = new ArrayList<>();
        final List<Object[]> arguments = new ArrayList<>();
        @Override public int update(String query, Object... args) {
            sql.add(query); arguments.add(args); return 1;
        }
    }
}
