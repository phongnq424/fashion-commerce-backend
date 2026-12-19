package com.fashioncommerce.fashioncommercebackend.commerce.completion;

/** Shared SQL predicates for the buyer's receipt action and its transactional guard. Alias: so. */
public final class ReceiptConfirmationPolicy {
    private ReceiptConfirmationPolicy() { }

    public static final String OPEN_RETURN_STATUSES_SQL = "('REQUESTED','APPROVED','RETURNING','RECEIVED')";

    public static final String OPEN_RETURN_SQL = """
            exists(select 1 from return_requests rr where rr.shop_order_id=so.id
                   and rr.status in """ + OPEN_RETURN_STATUSES_SQL + ")";

    public static final String OPEN_CLAIM_SQL = "(" + OPEN_RETURN_SQL + """
            or exists(select 1 from shipping_disputes d join shipments sh on sh.id=d.shipment_id
                      where sh.shop_order_id=so.id and d.status='OPEN'))
            """;

    public static final String CONFIRMABLE_SQL = """
            (so.status='DELIVERED' and so.buyer_received_confirmed_at is null and not
            """ + OPEN_CLAIM_SQL + ")";
}
