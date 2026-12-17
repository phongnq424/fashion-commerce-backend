package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.RecipientSnapshot;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GhnStagingProviderTests {
    private final ObjectMapper mapper = JsonMapper.builder().build();
    private final List<Call> calls = new ArrayList<>();

    @Test
    void createSendsNamesForTwoLevelAddressAndReusesClientOrderCode() {
        GhnStagingProvider ghn = provider(200, """
                {"code":200,"message":"Success","data":{"order_code":"LBK6XN","total_fee":33000,
                 "expected_delivery_time":"2026-12-20T16:59:59+07:00"}}""");

        var booking = ghn.book(parcel(150_000), "FCabc");

        assertThat(booking.trackingNumber()).isEqualTo("LBK6XN");
        assertThat(booking.feeMinor()).isEqualTo(33_000);
        assertThat(booking.estimatedDeliveryAt()).isNotNull();
        Call call = calls.getFirst();
        assertThat(URI.create(call.url()).getHost()).isEqualTo("dev-online-gateway.ghn.vn");
        assertThat(call.url()).endsWith("/shiip/public-api/v2/shipping-order/create");
        assertThat(call.headers()).containsEntry("Token", "staging-token").containsEntry("ShopId", "885");
        JsonNode body = mapper.readTree(call.body());
        assertThat(body.path("client_order_code").asString()).isEqualTo("FCabc");
        assertThat(body.path("cod_amount").asLong()).isEqualTo(150_000);
        assertThat(body.path("to_ward_name").asString()).isEqualTo("Phường Bến Nghé");
        assertThat(body.path("to_province_name").asString()).isEqualTo("TP Hồ Chí Minh");
        assertThat(body.path("is_new_to_address").asBoolean()).isTrue();
        assertThat(body.has("to_district_name")).isFalse();
        assertThat(body.path("service_type_id").asInt()).isEqualTo(2);
        assertThat(body.path("content").asString()).isNotBlank();
    }

    @Test
    void definitiveRejectionIsNotUncertain() {
        GhnStagingProvider ghn = provider(400, """
                {"code":400,"message":"Số điện thoại không hợp lệ","code_message_value":"PHONE_INVALID"}""");

        assertThatThrownBy(() -> ghn.book(parcel(0), "FCabc"))
                .isInstanceOfSatisfying(ShippingProviderException.class, ex -> {
                    assertThat(ex.getMessage()).isEqualTo("GHN_PHONE_INVALID");
                    assertThat(ex.uncertain()).isFalse();
                });
    }

    @Test
    void serverErrorOrTimeoutDuringCreateIsUncertain() {
        assertThatThrownBy(() -> provider(502, "<html>bad gateway</html>").book(parcel(0), "FCabc"))
                .isInstanceOfSatisfying(ShippingProviderException.class, ex -> assertThat(ex.uncertain()).isTrue());
        GhnStagingProvider timingOut = new GhnStagingProvider(mapper, (m, u, b, h) -> {
            throw new java.net.http.HttpTimeoutException("timeout");
        }, "staging-token", "885");
        assertThatThrownBy(() -> timingOut.book(parcel(0), "FCabc"))
                .isInstanceOfSatisfying(ShippingProviderException.class, ex -> assertThat(ex.uncertain()).isTrue());
    }

    @Test
    void quoteUsesWardIdForNewAddressAndRequiresAMapping() {
        GhnStagingProvider ghn = provider(200, "{\"code\":200,\"data\":{\"total\":36300,\"service_fee\":36300}}");
        assertThat(ghn.quote(parcelWithWard(90_210)).feeMinor()).isEqualTo(36_300);
        JsonNode body = mapper.readTree(calls.getFirst().body());
        assertThat(body.path("to_ward_id_v2").asInt()).isEqualTo(90_210);
        assertThat(body.path("is_new_to_address").asBoolean()).isTrue();
        assertThatThrownBy(() -> ghn.quote(parcel(0)))
                .isInstanceOfSatisfying(ShippingProviderException.class,
                        ex -> assertThat(ex.getMessage()).isEqualTo("GHN_ADDRESS_MAPPING_REQUIRED"));
    }

    @Test
    void trackingReadsStatusAndUpdateTime() {
        GhnStagingProvider ghn = provider(200, """
                {"code":200,"data":{"status":"delivering","updated_date":"2026-12-17T03:00:00Z",
                 "is_cod_collected":false}}""");
        var tracking = ghn.track("LBK6XN");
        assertThat(tracking.providerStatus()).isEqualTo("delivering");
        assertThat(tracking.occurredAt()).isEqualTo(java.time.Instant.parse("2026-12-17T03:00:00Z"));
        assertThat(calls.getFirst().method()).isEqualTo("GET");
        assertThat(calls.getFirst().url()).endsWith("detail?order_code=LBK6XN");
    }

    @Test
    void refusesWithoutCredentialsAndRejectsCodAboveGhnLimit() {
        GhnStagingProvider unconfigured = new GhnStagingProvider(mapper, (m, u, b, h) -> {
            throw new AssertionError("must not call the network");
        }, "", "");
        assertThat(unconfigured.available()).isFalse();
        assertThatThrownBy(() -> unconfigured.book(parcel(0), "FC1"))
                .hasMessage("GHN_STAGING_NOT_CONFIGURED");
        assertThatThrownBy(() -> provider(200, "{}").book(parcel(50_000_001), "FC1"))
                .hasMessage("GHN_COD_LIMIT_EXCEEDED");
    }

    @Test
    void stagingHostIsHardcodedAndThereIsNoProductionHost() {
        assertThat(GhnStagingProvider.BASE).startsWith("https://dev-online-gateway.ghn.vn/");
        assertThat(GhnStagingProvider.BASE).doesNotContain("://online-gateway.ghn.vn");
        assertThat(new GhnStagingProvider(mapper, null, "t", "1").sandbox()).isTrue();
    }

    private GhnStagingProvider provider(int status, String response) {
        return new GhnStagingProvider(mapper, (method, url, body, headers) -> {
            calls.add(new Call(method, url, body, headers));
            return new GhnStagingProvider.Transport.Response(status, response);
        }, "staging-token", "885");
    }

    static ShippingProvider.Parcel parcel(long cod) {
        return new ShippingProvider.Parcel("GHN", Map.of("contactName", "Shop A", "contactPhone", "0901234567"),
                recipient(), 800, 30, 20, 5, null, null, null, cod, 30_000, null, "Áo thun");
    }

    private static ShippingProvider.Parcel parcelWithWard(int wardId) {
        return new ShippingProvider.Parcel("GHN", Map.of(), recipient(), 800, 30, 20, 5, null, null, wardId,
                0, 30_000, null, "Áo thun");
    }

    static RecipientSnapshot recipient() {
        return new RecipientSnapshot("Nguyễn Văn A", "0912345678", "12 Lê Lợi", null, "Phường Bến Nghé", null,
                "TP Hồ Chí Minh", "79", null, "VN");
    }

    private record Call(String method, String url, String body, Map<String, String> headers) { }
}
