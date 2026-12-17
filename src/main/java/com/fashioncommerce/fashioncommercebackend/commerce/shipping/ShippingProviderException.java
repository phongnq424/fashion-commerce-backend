package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

/**
 * Carrier failure carrying only a stable error code. Messages never include credentials or payloads.
 * {@code uncertain} means the carrier may have created the order (timeout, 5xx), so the booking must be
 * retried with the same client order code instead of being treated as failed.
 */
public class ShippingProviderException extends RuntimeException {
    private final boolean uncertain;

    public ShippingProviderException(String code, boolean uncertain) {
        super(code, null, false, false);
        this.uncertain = uncertain;
    }

    public boolean uncertain() { return uncertain; }
}
