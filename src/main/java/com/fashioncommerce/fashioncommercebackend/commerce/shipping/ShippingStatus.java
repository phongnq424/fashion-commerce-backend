package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Carrier-neutral shipment states. Provider codes (GHN statuses, mock events, manual entries)
 * are normalized here so the rest of the system never depends on one carrier's vocabulary.
 */
public final class ShippingStatus {
    public static final String REQUESTED = "REQUESTED";
    public static final String CREATED = "CREATED";
    public static final String PICKED_UP = "PICKED_UP";
    public static final String IN_TRANSIT = "IN_TRANSIT";
    public static final String OUT_FOR_DELIVERY = "OUT_FOR_DELIVERY";
    public static final String DELIVERED = "DELIVERED";
    public static final String DELIVERY_FAILED = "DELIVERY_FAILED";
    public static final String RETURNING = "RETURNING";
    public static final String RETURNED = "RETURNED";
    public static final String CANCELLED = "CANCELLED";
    public static final String EXCEPTION = "EXCEPTION";

    /** States where the parcel has physically left the seller. */
    public static final Set<String> HANDED_OVER = Set.of(PICKED_UP, IN_TRANSIT, OUT_FOR_DELIVERY,
            DELIVERED, DELIVERY_FAILED, RETURNING, RETURNED, EXCEPTION);
    public static final Set<String> TERMINAL = Set.of(DELIVERED, RETURNED, CANCELLED);

    private static final Map<String, String> PROVIDER_CODES = Map.ofEntries(
            // GHN status codes, https://developer.ghn.dev/vi/docs/master-data/order-status
            Map.entry("ready_to_pick", CREATED), Map.entry("picking", CREATED),
            Map.entry("money_collect_picking", CREATED),
            Map.entry("picked", PICKED_UP),
            Map.entry("storing", IN_TRANSIT), Map.entry("sorting", IN_TRANSIT),
            Map.entry("transporting", IN_TRANSIT),
            Map.entry("delivering", OUT_FOR_DELIVERY), Map.entry("money_collect_delivering", OUT_FOR_DELIVERY),
            Map.entry("delivered", DELIVERED),
            Map.entry("delivery_fail", DELIVERY_FAILED),
            Map.entry("waiting_to_return", RETURNING), Map.entry("return", RETURNING),
            Map.entry("return_transporting", RETURNING), Map.entry("return_sorting", RETURNING),
            Map.entry("returning", RETURNING), Map.entry("return_fail", RETURNING),
            Map.entry("returned", RETURNED),
            Map.entry("cancel", CANCELLED),
            Map.entry("exception", EXCEPTION), Map.entry("lost", EXCEPTION),
            Map.entry("damage", EXCEPTION), Map.entry("scrap", EXCEPTION),
            // Normalized names, accepted from the mock/manual simulator.
            Map.entry("created", CREATED), Map.entry("picked_up", PICKED_UP),
            Map.entry("in_transit", IN_TRANSIT), Map.entry("out_for_delivery", OUT_FOR_DELIVERY),
            Map.entry("delivery_failed", DELIVERY_FAILED), Map.entry("cancelled", CANCELLED));

    private ShippingStatus() { }

    /** Returns the normalized state, or null when the provider code is unknown. */
    public static String normalize(String providerStatus) {
        if (providerStatus == null) return null;
        return PROVIDER_CODES.get(providerStatus.strip().toLowerCase(Locale.ROOT));
    }

    /**
     * Carrier events may arrive late, twice or out of order (webhook plus polling), so only
     * forward moves are applied. A stale or repeated event is ignored rather than rejected.
     */
    public static boolean canTransition(String current, String next) {
        if (current == null || next == null || current.equals(next) || TERMINAL.contains(current)) return false;
        return switch (next) {
            case CANCELLED -> Set.of(REQUESTED, CREATED).contains(current);
            case EXCEPTION -> !REQUESTED.equals(current);
            case RETURNING -> HANDED_OVER.contains(current) && !RETURNED.equals(current);
            case RETURNED -> HANDED_OVER.contains(current) || CREATED.equals(current);
            case DELIVERED -> !Set.of(RETURNING).contains(current);
            case IN_TRANSIT, OUT_FOR_DELIVERY -> Set.of(DELIVERY_FAILED, EXCEPTION).contains(current)
                    || rank(next) > rank(current);
            case DELIVERY_FAILED -> Set.of(PICKED_UP, IN_TRANSIT, OUT_FOR_DELIVERY).contains(current);
            default -> rank(next) > rank(current) && !Set.of(DELIVERY_FAILED, RETURNING, EXCEPTION).contains(current);
        };
    }

    private static int rank(String status) {
        return switch (status) {
            case REQUESTED -> 0;
            case CREATED -> 1;
            case PICKED_UP -> 2;
            case IN_TRANSIT -> 3;
            case OUT_FOR_DELIVERY -> 4;
            case DELIVERED -> 5;
            default -> -1;
        };
    }
}
