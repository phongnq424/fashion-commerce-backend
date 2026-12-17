package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingEventService.CarrierEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Fallback for missed GHN webhooks. Polling and webhook events share the inbox and the forward-only
 * transition rule, so the same status arriving through both paths is applied once.
 */
@Component
public class GhnStagingPolling {
    private static final Logger log = LoggerFactory.getLogger(GhnStagingPolling.class);
    private final ShippingRepository shipments;
    private final GhnStagingProvider provider;
    private final ShippingEventService events;
    private final boolean enabled;

    public GhnStagingPolling(ShippingRepository shipments, GhnStagingProvider provider, ShippingEventService events,
                             @Value("${shipping.ghn-staging.poll-enabled:false}") boolean enabled) {
        this.shipments = shipments;
        this.provider = provider;
        this.events = events;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${shipping.ghn-staging.poll-delay-ms:600000}",
            initialDelayString = "${shipping.ghn-staging.poll-delay-ms:600000}")
    public void poll() {
        if (!enabled || !provider.configured()) return;
        for (ShippingRepository.PollTarget target : shipments.pollTargets(100)) {
            try {
                var tracking = provider.track(target.trackingNumber());
                if (!target.status().equals(ShippingStatus.normalize(tracking.providerStatus()))) {
                    events.apply(event(target.id(), target.trackingNumber(), tracking));
                }
            } catch (ShippingProviderException ex) {
                log.warn("GHN Staging poll failed for shipment {}: {}", target.id(), ex.getMessage());
            } catch (RuntimeException ex) {
                log.warn("GHN Staging poll could not apply shipment {}: {}", target.id(), ex.getClass().getSimpleName());
            }
        }
    }

    /** Polling has no event id; the status itself is the dedupe key, since each status is applied once. */
    static CarrierEvent event(UUID shipmentId, String orderCode, ShippingProvider.Tracking tracking) {
        return new CarrierEvent(shipmentId, "GHN_POLL", orderCode + ":" + tracking.providerStatus(),
                tracking.providerStatus(), tracking.occurredAt(), null, null, null);
    }
}
