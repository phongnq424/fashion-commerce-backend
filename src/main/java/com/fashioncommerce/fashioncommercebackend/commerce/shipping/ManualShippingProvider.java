package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import org.springframework.stereotype.Component;

/**
 * Off-platform carrier handled by platform operations: the shop hands the parcel over, and only
 * operations staff record carrier events from the carrier's own evidence. Never contacts a carrier.
 * This installation is sandbox-only, including manual events.
 */
@Component
public class ManualShippingProvider implements ShippingProvider {
    @Override public String mode() { return "MANUAL"; }
    @Override public boolean sandbox() { return true; }

    @Override public Quote quote(Parcel parcel) {
        return new Quote(mode(), parcel.declaredShippingFeeMinor(), null, true);
    }

    @Override public Booking book(Parcel parcel, String clientOrderCode) {
        String code = parcel.trackingNumber() == null || parcel.trackingNumber().isBlank()
                ? "MANUAL-" + clientOrderCode : parcel.trackingNumber().strip();
        return new Booking(code, parcel.declaredShippingFeeMinor(), null, "ready_to_pick");
    }

    @Override public Tracking track(String trackingNumber) {
        throw new ShippingProviderException("MANUAL_TRACKING_IS_EVENT_DRIVEN", false);
    }
}
