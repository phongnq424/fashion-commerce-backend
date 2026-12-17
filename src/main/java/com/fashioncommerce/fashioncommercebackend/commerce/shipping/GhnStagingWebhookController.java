package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingEventService.CarrierEvent;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Map;

/**
 * GHN Staging order callback (https://developer.ghn.dev/vi/docs/webhook/callback-order-status).
 * GHN does not sign callbacks; the only authentication is a custom header configured in the GHN
 * developer portal ("Cấu hình webhook"), which must carry GHN_STAGING_WEBHOOK_SECRET.
 * Responses: 2xx = accepted (including ignored events), 4xx = permanent rejection (GHN stops retrying).
 */
@RestController
public class GhnStagingWebhookController {
    static final String SECRET_HEADER = "X-FC-Webhook-Secret";
    private final ShippingRepository shipments;
    private final ShippingEventService events;
    private final String secret;
    private final String shopId;

    public GhnStagingWebhookController(ShippingRepository shipments, ShippingEventService events,
                                       @Value("${shipping.ghn-staging.webhook-secret:}") String secret,
                                       @Value("${shipping.ghn-staging.shop-id:}") String shopId) {
        this.shipments = shipments;
        this.events = events;
        this.secret = secret == null ? "" : secret.strip();
        this.shopId = shopId == null ? "" : shopId.strip();
    }

    @PostMapping("/api/v1/shipping/webhooks/ghn-staging")
    public Map<String, String> receive(@RequestHeader(value = SECRET_HEADER, required = false) String supplied,
                                       @RequestBody JsonNode payload) {
        if (secret.length() < 16 || supplied == null || !MessageDigest.isEqual(
                secret.getBytes(StandardCharsets.UTF_8), supplied.strip().getBytes(StandardCharsets.UTF_8))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SHIPPING_WEBHOOK_DENIED", "Webhook secret invalid");
        }
        if (!shopId.equals(text(payload, "ShopID"))) return outcome("IGNORED_OTHER_SHOP");
        String type = text(payload, "Type");
        if (!"switch_status".equalsIgnoreCase(type)) return outcome("IGNORED_TYPE");
        String code = text(payload, "OrderCode");
        String time = text(payload, "Time");
        String status = text(payload, "Status");
        if (code.isBlank() || time.isBlank() || status.isBlank()) throw new ApiException(HttpStatus.BAD_REQUEST,
                "SHIPPING_WEBHOOK_INVALID", "Missing GHN event fields");
        Instant occurredAt = GhnStagingProvider.parseInstant(time);
        if (occurredAt == null) throw new ApiException(HttpStatus.BAD_REQUEST,
                "SHIPPING_WEBHOOK_INVALID", "Invalid GHN event time");
        var shipmentId = shipments.idByTracking("GHN_STAGING", code);
        if (shipmentId.isEmpty()) return outcome("IGNORED_UNKNOWN_ORDER");
        String reason = text(payload, "Reason");
        // GHN documents OrderCode + Type + Time as the deduplication key.
        var result = events.apply(new CarrierEvent(shipmentId.get(), "GHN_WEBHOOK", code + ":" + type + ":" + time,
                status, occurredAt, null, text(payload, "Warehouse"),
                reason.isBlank() ? text(payload, "Description") : reason));
        return outcome(result.name());
    }

    private static String text(JsonNode payload, String field) {
        JsonNode node = payload.path(field);
        return node.isMissingNode() || node.isNull() ? "" : node.asString("").strip();
    }

    private static Map<String, String> outcome(String value) { return Map.of("outcome", value); }
}
