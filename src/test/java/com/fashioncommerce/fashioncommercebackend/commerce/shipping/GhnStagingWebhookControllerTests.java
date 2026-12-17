package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingEventService.CarrierEvent;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

class GhnStagingWebhookControllerTests {
    private static final String SECRET = "0123456789abcdef-secret";
    private final ShippingRepository shipments = mock(ShippingRepository.class);
    private final ShippingEventService events = mock(ShippingEventService.class);
    private final GhnStagingWebhookController controller =
            new GhnStagingWebhookController(shipments, events, SECRET, "885");
    private final UUID shipmentId = UUID.randomUUID();

    @Test
    void rejectsMissingOrWrongSecret() {
        assertThatThrownBy(() -> controller.receive(null, payload("885", "switch_status")))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getStatus().value()).isEqualTo(403));
        assertThatThrownBy(() -> controller.receive("wrong", payload("885", "switch_status")))
                .isInstanceOf(ApiException.class);
        verifyNoInteractions(events);
    }

    @Test
    void weakConfiguredSecretDisablesTheEndpoint() {
        var weak = new GhnStagingWebhookController(shipments, events, "short", "885");
        assertThatThrownBy(() -> weak.receive("short", payload("885", "switch_status"))).isInstanceOf(ApiException.class);
    }

    @Test
    void appliesStatusWithGhnDocumentedDedupeKey() {
        when(shipments.idByTracking("GHN_STAGING", "LBK6XN")).thenReturn(Optional.of(shipmentId));
        when(events.apply(any())).thenReturn(ShippingEventService.Outcome.APPLIED);

        assertThat(controller.receive(SECRET, payload("885", "switch_status"))).containsEntry("outcome", "APPLIED");

        verify(events).apply(argThat((CarrierEvent e) -> e.shipmentId().equals(shipmentId)
                && e.externalKey().equals("LBK6XN:switch_status:2026-12-17T04:49:47.811Z")
                && e.providerStatus().equals("delivering") && e.source().equals("GHN_WEBHOOK")));
    }

    @Test
    void acknowledgesButIgnoresOtherShopsTypesAndUnknownOrders() {
        assertThat(controller.receive(SECRET, payload("999", "switch_status"))).containsEntry("outcome", "IGNORED_OTHER_SHOP");
        assertThat(controller.receive(SECRET, payload("885", "update_weight"))).containsEntry("outcome", "IGNORED_TYPE");
        when(shipments.idByTracking(any(), any())).thenReturn(Optional.empty());
        assertThat(controller.receive(SECRET, payload("885", "switch_status")))
                .containsEntry("outcome", "IGNORED_UNKNOWN_ORDER");
        verifyNoInteractions(events);
    }

    private static tools.jackson.databind.JsonNode payload(String shop, String type) {
        return JsonMapper.builder().build().readTree("""
                {"ShopID":%s,"Type":"%s","OrderCode":"LBK6XN","ClientOrderCode":"FC1","Status":"delivering",
                 "Time":"2026-12-17T04:49:47.811Z","CODAmount":229000,"Description":"Đang giao hàng"}
                """.formatted(shop, type));
    }
}
