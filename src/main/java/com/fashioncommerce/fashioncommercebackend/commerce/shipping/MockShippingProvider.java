package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * Free, offline carrier used for development and demos. Fees are deterministic so tests and
 * screenshots are stable; status changes come only from the operations simulator.
 */
@Component
public class MockShippingProvider implements ShippingProvider {
    static final long BASE_FEE_MINOR = 16_500;
    static final long PER_STEP_MINOR = 2_500;
    static final int STEP_GRAM = 500;

    @Override public String mode() { return "MOCK"; }
    @Override public boolean sandbox() { return true; }

    @Override public Quote quote(Parcel parcel) {
        int billable = Math.max(parcel.weightGram(), volumetricGram(parcel));
        long steps = Math.max(0, (billable - 1) / STEP_GRAM);
        long fee = BASE_FEE_MINOR + steps * PER_STEP_MINOR;
        return new Quote(mode(), fee, Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.HOURS), true);
    }

    @Override public Booking book(Parcel parcel, String clientOrderCode) {
        Quote quote = quote(parcel);
        // Deterministic code: a retried booking returns the same tracking number, like GHN does.
        return new Booking("MOCK-" + clientOrderCode, quote.feeMinor(), quote.estimatedDeliveryAt(), "ready_to_pick");
    }

    @Override public Tracking track(String trackingNumber) {
        throw new ShippingProviderException("MOCK_TRACKING_IS_EVENT_DRIVEN", false);
    }

    /** Same divisor as GHN converted weight: L x W x H / 5000 in kilograms. */
    static int volumetricGram(Parcel parcel) {
        long cubic = (long) parcel.lengthCm() * parcel.widthCm() * parcel.heightCm();
        return (int) Math.min(Integer.MAX_VALUE, cubic / 5);
    }
}
