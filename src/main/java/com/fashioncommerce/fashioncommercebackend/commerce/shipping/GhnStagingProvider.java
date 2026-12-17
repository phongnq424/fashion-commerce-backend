package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * GHN adapter pinned to the Staging gateway (https://developer.ghn.dev/vi). There is deliberately no
 * configuration key for the host, so a Production token can never be used to create real orders here.
 * The token is read from the environment only and is never logged, persisted or returned to clients.
 */
@Component
public class GhnStagingProvider implements ShippingProvider {
    static final String STAGING_HOST = "dev-online-gateway.ghn.vn";
    static final String BASE = "https://" + STAGING_HOST + "/shiip/public-api/v2/shipping-order/";
    static final long MAX_COD_MINOR = 50_000_000;

    private final ObjectMapper mapper;
    private final Transport transport;
    private final String token;
    private final String shopId;

    @Autowired
    public GhnStagingProvider(ObjectMapper mapper,
                              @Value("${shipping.ghn-staging.token:}") String token,
                              @Value("${shipping.ghn-staging.shop-id:}") String shopId) {
        this(mapper, new JdkTransport(), token, shopId);
    }

    GhnStagingProvider(ObjectMapper mapper, Transport transport, String token, String shopId) {
        this.mapper = mapper;
        this.transport = transport;
        this.token = token == null ? "" : token.strip();
        this.shopId = shopId == null ? "" : shopId.strip();
    }

    @Override public String mode() { return "GHN_STAGING"; }
    @Override public boolean sandbox() { return true; }
    @Override public boolean available() { return configured(); }

    public boolean configured() { return !token.isBlank() && shopId.matches("[0-9]{1,12}"); }

    public String shopId() { return shopId; }

    @Override public Quote quote(Parcel p) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (p.ghnToWardIdV2() != null) {
            // Two-level address system (province + ward) used by GHN since 07/2025.
            body.put("is_new_to_address", true);
            body.put("to_ward_id_v2", p.ghnToWardIdV2());
            body.put("to_address_v2", p.destination().addressLine1());
        } else if (p.ghnToDistrictId() != null && p.ghnToWardCode() != null && !p.ghnToWardCode().isBlank()) {
            body.put("to_district_id", p.ghnToDistrictId());
            body.put("to_ward_code", p.ghnToWardCode().strip());
        } else {
            throw new ShippingProviderException("GHN_ADDRESS_MAPPING_REQUIRED", false);
        }
        body.put("service_type_id", serviceType(p));
        body.put("weight", p.weightGram());
        body.put("length", p.lengthCm());
        body.put("width", p.widthCm());
        body.put("height", p.heightCm());
        body.put("insurance_value", 0);
        body.put("cod_value", requireCod(p));
        JsonNode data = call("POST", BASE + "fee", body, false).path("data");
        long total = data.path("total").asLong(-1);
        if (total < 0) throw new ShippingProviderException("GHN_RESPONSE_INVALID", false);
        return new Quote(mode(), total, null, true);
    }

    @Override public Booking book(Parcel p, String clientOrderCode) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("client_order_code", clientOrderCode);
        body.put("payment_type_id", 1);
        body.put("required_note", "CHOXEMHANGKHONGTHU");
        body.put("to_name", p.destination().recipientName());
        body.put("to_phone", p.destination().recipientPhone());
        body.put("to_address", p.destination().addressLine1());
        body.put("to_ward_name", p.destination().ward());
        body.put("to_province_name", p.destination().province());
        String district = p.destination().district();
        if (district == null || district.isBlank()) {
            body.put("is_new_to_address", true);
        } else {
            body.put("to_district_name", district);
        }
        // Pickup address defaults to the GHN Staging shop profile; only the contact is overridden.
        putIfText(body, "from_name", p.origin().get("contactName"));
        putIfText(body, "from_phone", p.origin().get("contactPhone"));
        body.put("cod_amount", requireCod(p));
        body.put("insurance_value", 0);
        body.put("weight", p.weightGram());
        body.put("length", p.lengthCm());
        body.put("width", p.widthCm());
        body.put("height", p.heightCm());
        body.put("service_type_id", serviceType(p));
        String content = p.contentSummary() == null || p.contentSummary().isBlank()
                ? "Fashion Commerce " + clientOrderCode : p.contentSummary();
        body.put("content", truncate(content, 2000));
        body.put("items", List.of(Map.of("name", truncate(content, 512), "quantity", 1,
                "weight", p.weightGram(), "length", p.lengthCm(), "width", p.widthCm(), "height", p.heightCm())));
        body.put("note", "Sandbox order - Fashion Commerce " + clientOrderCode);
        JsonNode data = call("POST", BASE + "create", body, true).path("data");
        String code = data.path("order_code").asString("");
        if (code.isBlank()) throw new ShippingProviderException("GHN_RESPONSE_INVALID", true);
        return new Booking(code, data.path("total_fee").asLong(0),
                parseInstant(data.path("expected_delivery_time").asString(null)), "ready_to_pick");
    }

    @Override public Tracking track(String trackingNumber) {
        String url = BASE + "detail?order_code=" + URLEncoder.encode(trackingNumber, StandardCharsets.UTF_8);
        JsonNode data = call("GET", url, null, false).path("data");
        String status = data.path("status").asString("");
        if (status.isBlank()) throw new ShippingProviderException("GHN_RESPONSE_INVALID", false);
        Instant updated = parseInstant(data.path("updated_date").asString(null));
        return new Tracking(status, updated == null ? Instant.now() : updated,
                data.path("is_cod_collected").asBoolean(false), data.path("is_cod_transferred").asBoolean(false));
    }

    private JsonNode call(String method, String url, Object body, boolean create) {
        if (!configured()) throw new ShippingProviderException("GHN_STAGING_NOT_CONFIGURED", false);
        if (!URI.create(url).getHost().equals(STAGING_HOST)) {
            throw new IllegalStateException("GHN adapter is restricted to the staging gateway");
        }
        Transport.Response response;
        try {
            response = transport.send(method, url, body == null ? null : mapper.writeValueAsString(body),
                    Map.of("Token", token, "ShopId", shopId, "Content-Type", "application/json"));
        } catch (IOException | RuntimeException ex) {
            // A timed-out create may have succeeded remotely. The caller must retry with the same code.
            throw new ShippingProviderException("GHN_STAGING_UNAVAILABLE", create);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ShippingProviderException("GHN_STAGING_UNAVAILABLE", create);
        }
        JsonNode json;
        try { json = mapper.readTree(response.body() == null ? "" : response.body()); }
        catch (RuntimeException ex) { throw new ShippingProviderException("GHN_RESPONSE_INVALID", create); }
        if (response.status() >= 500 || response.status() == 408 || response.status() == 429) {
            throw new ShippingProviderException("GHN_STAGING_UNAVAILABLE", create);
        }
        if (response.status() != 200 || json.path("code").asInt(0) != 200) {
            // 4xx is a definitive rejection: GHN did not create anything.
            throw new ShippingProviderException(rejection(json), false);
        }
        return json;
    }

    private static String rejection(JsonNode json) {
        String code = json.path("code_message_value").asString("");
        if (code.isBlank()) code = json.path("code_message").asString("");
        code = code.replaceAll("[^A-Za-z0-9_]", "");
        return code.isBlank() ? "GHN_STAGING_REJECTED" : "GHN_" + truncate(code, 60);
    }

    private static long requireCod(Parcel p) {
        if (p.codMinor() > MAX_COD_MINOR) throw new ShippingProviderException("GHN_COD_LIMIT_EXCEEDED", false);
        return p.codMinor();
    }

    private static int serviceType(Parcel p) { return p.weightGram() < 20_000 ? 2 : 5; }

    private static void putIfText(Map<String, Object> body, String key, Object value) {
        if (value instanceof String text && !text.isBlank()) body.put(key, text.strip());
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    static Instant parseInstant(String value) {
        if (value == null || value.isBlank() || "null".equals(value)) return null;
        try { return OffsetDateTime.parse(value).toInstant(); }
        catch (Exception ignored) {
            try { return Instant.parse(value); } catch (Exception alsoIgnored) { return null; }
        }
    }

    /** HTTP seam so the adapter can be tested without network access. */
    interface Transport {
        Response send(String method, String url, String body, Map<String, String> headers)
                throws IOException, InterruptedException;
        record Response(int status, String body) { }
    }

    static final class JdkTransport implements Transport {
        private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();

        @Override public Response send(String method, String url, String body, Map<String, String> headers)
                throws IOException, InterruptedException {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10));
            headers.forEach(builder::header);
            builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(), response.body());
        }
    }
}
