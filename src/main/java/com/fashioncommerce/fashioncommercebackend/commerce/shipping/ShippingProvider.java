package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.RecipientSnapshot;

import java.time.Instant;
import java.util.Map;

/**
 * Carrier port. Every implementation is non-production by construction: MOCK and MANUAL never
 * call a carrier, and GHN_STAGING has its staging host fixed in code with no override.
 */
public interface ShippingProvider {
    String mode();

    /** True when the provider is usable now (credentials present, etc.). */
    default boolean available() { return true; }

    /** True when events from this provider are sandbox data that must never reach the payable ledger. */
    boolean sandbox();

    Quote quote(Parcel parcel);

    /**
     * Creates the carrier order. Must be safe to call again with the same clientOrderCode after a
     * timeout: GHN returns the existing order for a reused client_order_code.
     */
    Booking book(Parcel parcel, String clientOrderCode);

    Tracking track(String trackingNumber);

    record Parcel(String carrierCode, Map<String, Object> origin, RecipientSnapshot destination,
                  int weightGram, int lengthCm, int widthCm, int heightCm,
                  Integer ghnToDistrictId, String ghnToWardCode, Integer ghnToWardIdV2,
                  long codMinor, long declaredShippingFeeMinor, String trackingNumber,
                  String contentSummary) { }

    record Quote(String mode, long feeMinor, Instant estimatedDeliveryAt, boolean sandbox) { }

    record Booking(String trackingNumber, long feeMinor, Instant estimatedDeliveryAt, String providerStatus) { }

    record Tracking(String providerStatus, Instant occurredAt, boolean codCollected, boolean codTransferred) { }
}
