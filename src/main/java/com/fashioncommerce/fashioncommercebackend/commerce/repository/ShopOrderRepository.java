package com.fashioncommerce.fashioncommercebackend.commerce.repository;

import com.fashioncommerce.fashioncommercebackend.commerce.completion.ClaimWindowPolicy;
import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;

@Repository
public class ShopOrderRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final ClaimWindowPolicy claimWindow;
    private final com.fashioncommerce.fashioncommercebackend.common.asset.AssetUrlResolver assetUrls;

    public ShopOrderRepository(JdbcTemplate jdbc, ObjectMapper mapper,
                               com.fashioncommerce.fashioncommercebackend.common.asset.AssetUrlResolver assetUrls,
                               ClaimWindowPolicy claimWindow) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.assetUrls = assetUrls;
        this.claimWindow = claimWindow;
    }

    /**
     * SQL value of a shop order's claim deadline: carrier delivery time + the shop's return window AT THIS MOMENT.
     * Written once (coalesce keeps an existing deadline), so later changes to shop settings never move it.
     */
    private String claimDeadlineSql() {
        return "coalesce((select sh.delivered_at from shipments sh where sh.shop_order_id=shop_orders.id),now())"
                + " + " + claimWindow.intervalSql(
                "(select ss.return_window_days from shop_settings ss where ss.shop_id=shop_orders.shop_id)");
    }

    /** Self-healing for delivered orders that have no deadline yet (e.g. delivered before the column existed). */
    public int fillMissingClaimDeadlines() {
        return jdbc.update("update shop_orders set claim_deadline_at=" + claimDeadlineSql()
                + " where status='DELIVERED' and claim_deadline_at is null");
    }

    public List<ShopOrderSummaryResponse> summaries(UUID shopId, String status, int limitPlusOne, int offset) {
        String statusFilter = status == null ? "" : " and so.status=?";
        List<Object> args = new ArrayList<>(List.of(shopId));
        if (status != null) args.add(status);
        args.add(limitPlusOne);
        args.add(offset);
        return jdbc.query("""
                select so.id,so.order_id,o.order_number,so.shop_order_number,so.status,
                       o.payment_method,o.currency,so.total_minor,o.placed_at,so.updated_at,
                       (select count(*) from order_items oi where oi.shop_order_id=so.id) item_count
                from shop_orders so join orders o on o.id=so.order_id
                where so.shop_id=?""" + statusFilter + " " + """
                order by o.placed_at desc,so.id desc limit ? offset ?
                """, (rs, row) -> new ShopOrderSummaryResponse(
                rs.getObject("id", UUID.class), rs.getObject("order_id", UUID.class),
                rs.getString("order_number"), rs.getString("shop_order_number"), rs.getString("status"),
                PaymentMethod.valueOf(rs.getString("payment_method")), rs.getString("currency"),
                rs.getLong("total_minor"), rs.getInt("item_count"), instant(rs, "placed_at"),
                instant(rs, "updated_at")), args.toArray());
    }

    public Optional<ShopOrderDetailResponse> detail(UUID shopId, UUID shopOrderId) {
        Optional<ShopOrderDetailRow> row = jdbc.query("""
                select so.id,so.order_id,o.order_number,so.shop_id,so.shop_order_number,so.status,
                       o.buyer_id,o.payment_method,o.currency,o.recipient_snapshot::text,
                       so.items_subtotal_minor,so.shipping_fee_minor,so.discount_total_minor,so.total_minor,
                       o.buyer_note,so.seller_note,o.placed_at,so.confirmed_at,so.cancelled_at,so.completed_at,
                       so.shipping_plan::text
                from shop_orders so join orders o on o.id=so.order_id
                where so.shop_id=? and so.id=?
                """, this::mapDetailRow, shopId, shopOrderId).stream().findFirst();
        return row.map(value -> value.response(items(shopOrderId), shipment(shopOrderId).orElse(null)));
    }

    public Optional<ShopOrderStateRow> forUpdate(UUID shopId, UUID shopOrderId) {
        return jdbc.query("""
                select so.id,so.order_id,so.shop_id,so.status,so.shipping_fee_minor,
                       o.buyer_id,o.status order_status
                from shop_orders so join orders o on o.id=so.order_id
                where so.shop_id=? and so.id=? for update of o,so
                """, (rs, row) -> new ShopOrderStateRow(
                rs.getObject("id", UUID.class), rs.getObject("order_id", UUID.class),
                rs.getObject("shop_id", UUID.class), rs.getString("status"),
                rs.getLong("shipping_fee_minor"), rs.getObject("buyer_id", UUID.class),
                rs.getString("order_status")), shopId, shopOrderId).stream().findFirst();
    }

    public void transition(ShopOrderStateRow order, String toStatus, UUID actor, String note) {
        String timestamps = switch (toStatus) {
            case "PROCESSING" -> ",confirmed_at=coalesce(confirmed_at,now())";
            case "CANCELLED" -> ",cancelled_at=coalesce(cancelled_at,now())";
            case "COMPLETED" -> ",completed_at=coalesce(completed_at,now())";
            case "DELIVERED" -> ",claim_deadline_at=coalesce(claim_deadline_at," + claimDeadlineSql() + ")";
            default -> "";
        };
        String sellerNote = "PROCESSING".equals(toStatus) ? ",seller_note=coalesce(?,seller_note)" : "";
        List<Object> args = new ArrayList<>();
        if (!sellerNote.isEmpty()) args.add(nullable(note));
        args.add(order.id());
        args.add(order.status());
        if (jdbc.update("update shop_orders set status=?" + timestamps + sellerNote
                + " where id=? and status=?", prepend(toStatus, args)) != 1) {
            throw new IllegalStateException("Shop order state changed while locked");
        }
        insertHistory(null, order.id(), order.status(), toStatus, actor, note);
        if ("CANCELLED".equals(toStatus)) {
            cancelCodCollection(order.id(), actor, note);
            releaseShopVoucher(order.id());
        }
    }

    public OriginConfiguration origin(UUID shopId, String carrierCode) {
        return jdbc.query("""
                select sp.code,a.contact_name,a.contact_phone,a.province_code,a.province_name,
                       a.ward_code,a.ward_name,a.address_detail
                from shop_shipping_configs c
                join shipping_providers sp on sp.id=c.provider_id
                join shop_pickup_addresses a on a.id=c.pickup_address_id and a.shop_id=c.shop_id
                where c.shop_id=? and upper(sp.code)=upper(?) and c.is_enabled and sp.is_active and a.is_active
                """, (rs, row) -> new OriginConfiguration(rs.getString("code"), originSnapshot(rs)),
                shopId, carrierCode).stream().findFirst().orElse(null);
    }

    public Optional<ShipmentStateRow> shipmentForUpdate(UUID shopOrderId) {
        return jdbc.query("""
                select id,shop_order_id,status from shipments where shop_order_id=? for update
                """, (rs, row) -> new ShipmentStateRow(rs.getObject("id", UUID.class),
                rs.getObject("shop_order_id", UUID.class), rs.getString("status")), shopOrderId)
                .stream().findFirst();
    }

    /** A carrier booking is live: confirmed by the carrier and not cancelled since. */
    public boolean hasActiveShipment(UUID shopOrderId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from shipments where shop_order_id=?
                    and request_state='CONFIRMED' and status<>'CANCELLED')
                """, Boolean.class, shopOrderId));
    }

    public void updateShipment(ShipmentStateRow shipment, String toStatus, String location,
                               String description, Instant occurredAt) {
        String delivered = "DELIVERED".equals(toStatus) ? ",delivered_at=coalesce(delivered_at,?)" : "";
        List<Object> args = new ArrayList<>(List.of(toStatus));
        if (!delivered.isEmpty()) args.add(timestamp(occurredAt));
        args.add(shipment.id());
        args.add(shipment.status());
        if (jdbc.update("update shipments set status=?" + delivered + " where id=? and status=?", args.toArray()) != 1) {
            throw new IllegalStateException("Shipment state changed while locked");
        }
        jdbc.update("""
                insert into shipment_events (id,shipment_id,status,location,description,occurred_at)
                values (?,?,?,?,?,?)
                """, UUID.randomUUID(), shipment.id(), toStatus, nullable(location), nullable(description),
                timestamp(occurredAt));
    }

    public AggregateResult synchronizeOrder(UUID orderId, UUID actor, String note) {
        AggregateOrderRow order = jdbc.query("""
                select id,buyer_id,status from orders where id=? for update
                """, (rs, row) -> new AggregateOrderRow(rs.getObject("id", UUID.class),
                rs.getObject("buyer_id", UUID.class), rs.getString("status")), orderId)
                .stream().findFirst().orElseThrow();
        List<String> statuses = jdbc.queryForList(
                "select status from shop_orders where order_id=? order by id", String.class, orderId);
        String next = aggregateStatus(statuses);
        Totals totals = jdbc.query("""
                select coalesce(sum(items_subtotal_minor) filter (where status<>'CANCELLED'),0) items,
                       coalesce(sum(shipping_fee_minor) filter (where status<>'CANCELLED'),0) shipping,
                       coalesce(sum(discount_total_minor) filter (where status<>'CANCELLED'),0) discount
                from shop_orders where order_id=?
                """, (rs, row) -> new Totals(rs.getLong("items"), rs.getLong("shipping"),
                rs.getLong("discount")), orderId).getFirst();
        long grandTotal = Math.subtractExact(Math.addExact(totals.items(), totals.shipping()), totals.discount());
        List<String> activeStatuses = statuses.stream().filter(status -> !"CANCELLED".equals(status)).toList();
        // Delivery is not completion: the parent order completes only after every shop order has
        // passed its claim window or been confirmed by the buyer.
        boolean fulfilled = !activeStatuses.isEmpty() && activeStatuses.stream().allMatch("COMPLETED"::equals);
        jdbc.update("""
                update orders set status=?,items_subtotal_minor=?,shipping_fee_minor=?,discount_total_minor=?,
                    grand_total_minor=?,completed_at=case when ? then coalesce(completed_at,now()) else completed_at end,
                    cancelled_at=case when ? then coalesce(cancelled_at,now()) else cancelled_at end
                where id=?
                """, next, totals.items(), totals.shipping(), totals.discount(), grandTotal, fulfilled,
                "CANCELLED".equals(next), orderId);
        jdbc.update("""
                update payment_intents set amount_minor=?,
                    status=case when ?=0 and status in ('CREATED','PENDING','AWAITING_COLLECTION')
                                then 'CANCELLED' else status end
                where order_id=? and status in ('CREATED','PENDING','AWAITING_COLLECTION')
                """, grandTotal, grandTotal, orderId);
        synchronizeCodPayment(orderId);
        if (!order.status().equals(next)) insertHistory(orderId, null, order.status(), next, actor, note);
        return new AggregateResult(order.buyerId(), order.status(), next, grandTotal);
    }

    public Optional<ShipmentResponse> shipment(UUID shopOrderId) {
        Optional<ShipmentRow> shipment = jdbc.query("""
                select id,carrier_code,service_code,tracking_number,origin_snapshot::text,
                       destination_snapshot::text,shipping_fee_minor,status,shipped_at,
                       estimated_delivery_at,delivered_at,created_at,updated_at
                from shipments where shop_order_id=?
                """, this::mapShipment, shopOrderId).stream().findFirst();
        return shipment.map(row -> row.response(events(row.id())));
    }

    private List<ShipmentEventResponse> events(UUID shipmentId) {
        return jdbc.query("""
                select id,status,location,description,occurred_at,created_at from shipment_events
                where shipment_id=? order by occurred_at,created_at,id
                """, (rs, row) -> new ShipmentEventResponse(rs.getObject("id", UUID.class),
                rs.getString("status"), rs.getString("location"), rs.getString("description"),
                instant(rs, "occurred_at"), instant(rs, "created_at")), shipmentId);
    }

    private List<OrderItemResponse> items(UUID shopOrderId) {
        return jdbc.query("""
                select id,product_id,variant_id,seller_sku_snapshot,product_name_snapshot,
                       options_snapshot::text,unit_price_minor,quantity,discount_minor,line_total_minor,image_key_snapshot
                from order_items where shop_order_id=? order by created_at,id
                """, (rs, row) -> new OrderItemResponse(rs.getObject("id", UUID.class),
                rs.getObject("product_id", UUID.class), rs.getObject("variant_id", UUID.class),
                rs.getString("seller_sku_snapshot"), rs.getString("product_name_snapshot"),
                map(rs.getString("options_snapshot"), new TypeReference<Map<String, String>>() { }),
                rs.getLong("unit_price_minor"), rs.getInt("quantity"),
                rs.getLong("discount_minor"), rs.getLong("line_total_minor"),
                assetUrls.publicUrl(rs.getString("image_key_snapshot"))), shopOrderId);
    }

    private ShopOrderDetailRow mapDetailRow(ResultSet rs, int row) throws SQLException {
        return new ShopOrderDetailRow(rs.getObject("id", UUID.class), rs.getObject("order_id", UUID.class),
                rs.getString("order_number"), rs.getObject("shop_id", UUID.class),
                rs.getString("shop_order_number"), rs.getString("status"),
                rs.getObject("buyer_id", UUID.class), PaymentMethod.valueOf(rs.getString("payment_method")),
                rs.getString("currency"), map(rs.getString("recipient_snapshot"), RecipientSnapshot.class),
                rs.getLong("items_subtotal_minor"), rs.getLong("shipping_fee_minor"),
                rs.getLong("discount_total_minor"), rs.getLong("total_minor"), rs.getString("buyer_note"),
                rs.getString("seller_note"), instant(rs, "placed_at"), nullableInstant(rs, "confirmed_at"),
                nullableInstant(rs, "cancelled_at"), nullableInstant(rs, "completed_at"),
                rs.getString("shipping_plan") == null ? null : map(rs.getString("shipping_plan"), ShippingPlan.class));
    }

    private ShipmentRow mapShipment(ResultSet rs, int row) throws SQLException {
        return new ShipmentRow(rs.getObject("id", UUID.class), rs.getString("carrier_code"),
                rs.getString("service_code"), rs.getString("tracking_number"),
                map(rs.getString("origin_snapshot"), new TypeReference<Map<String, Object>>() { }),
                map(rs.getString("destination_snapshot"), RecipientSnapshot.class),
                rs.getLong("shipping_fee_minor"), rs.getString("status"),
                nullableInstant(rs, "shipped_at"), nullableInstant(rs, "estimated_delivery_at"),
                nullableInstant(rs, "delivered_at"), instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private void insertHistory(UUID orderId, UUID shopOrderId, String fromStatus, String toStatus,
                               UUID actor, String note) {
        jdbc.update("""
                insert into order_status_history
                    (order_id,shop_order_id,from_status,to_status,actor_user_id,note)
                values (?,?,?,?,?,?)
                """, orderId, shopOrderId, fromStatus, toStatus, actor, nullable(note));
    }

    private void cancelCodCollection(UUID shopOrderId, UUID actor, String note) {
        jdbc.update("""
                insert into cod_collection_events
                    (id,cod_collection_id,from_status,to_status,actor_user_id,reason,occurred_at)
                select gen_random_uuid(),id,status,'CANCELLED',?,?,now() from cod_collections
                where shop_order_id=? and status in ('AWAITING_COLLECTION','COLLECTION_FAILED')
                """, actor, nullable(note), shopOrderId);
        jdbc.update("""
                update cod_collections set status='CANCELLED',failure_reason=null,version=version+1
                where shop_order_id=? and status in ('AWAITING_COLLECTION','COLLECTION_FAILED')
                """, shopOrderId);
    }

    private void releaseShopVoucher(UUID shopOrderId) {
        List<UUID> voucherIds = jdbc.queryForList("""
                select voucher_id from voucher_redemptions
                where shop_order_id=? and status='APPLIED' order by voucher_id
                """, UUID.class, shopOrderId);
        if (voucherIds.isEmpty()) return;
        jdbc.update("""
                update voucher_redemptions set status='RELEASED'
                where shop_order_id=? and status='APPLIED'
                """, shopOrderId);
        for (UUID voucherId : voucherIds) {
            jdbc.update("""
                    update vouchers set used_count=greatest(0,used_count-1),version=version+1 where id=?
                    """, voucherId);
        }
    }

    private void synchronizeCodPayment(UUID orderId) {
        jdbc.update("""
                update payment_intents pi set
                    status=case
                        when not exists(select 1 from cod_collections c
                                        where c.payment_intent_id=pi.id and c.status<>'CANCELLED')
                            then 'CANCELLED'
                        when not exists(select 1 from cod_collections c
                                        where c.payment_intent_id=pi.id and c.status<>'CANCELLED'
                                          and c.status not in ('COLLECTED','RECONCILED'))
                            then 'PAID'
                        when not exists(select 1 from cod_collections c
                                        where c.payment_intent_id=pi.id and c.status<>'CANCELLED'
                                          and c.status<>'COLLECTION_FAILED')
                            then 'FAILED'
                        else 'AWAITING_COLLECTION'
                    end,
                    paid_at=case
                        when not exists(select 1 from cod_collections c
                                        where c.payment_intent_id=pi.id and c.status<>'CANCELLED'
                                          and c.status not in ('COLLECTED','RECONCILED'))
                             and exists(select 1 from cod_collections c
                                        where c.payment_intent_id=pi.id and c.status<>'CANCELLED')
                            then coalesce(pi.paid_at,now())
                        else null
                    end
                where pi.order_id=? and pi.method='COD'
                """, orderId);
    }

    private static Map<String, Object> originSnapshot(ResultSet rs) throws SQLException {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("contactName", rs.getString("contact_name"));
        snapshot.put("contactPhone", rs.getString("contact_phone"));
        snapshot.put("provinceCode", rs.getString("province_code"));
        snapshot.put("provinceName", rs.getString("province_name"));
        snapshot.put("wardCode", rs.getString("ward_code"));
        snapshot.put("wardName", rs.getString("ward_name"));
        snapshot.put("addressDetail", rs.getString("address_detail"));
        return snapshot;
    }

    private static String aggregateStatus(List<String> statuses) {
        if (statuses.isEmpty()) throw new IllegalStateException("Order has no shop orders");
        long cancelled = statuses.stream().filter("CANCELLED"::equals).count();
        if (cancelled == statuses.size()) return "CANCELLED";
        if (cancelled > 0) return "PARTIALLY_CANCELLED";
        if (statuses.stream().allMatch("COMPLETED"::equals)) {
            return "COMPLETED";
        }
        if (statuses.stream().allMatch(status -> Set.of("SHIPPED", "DELIVERED", "COMPLETED").contains(status))) {
            return "SHIPPED";
        }
        if (statuses.stream().anyMatch(status -> Set.of("SHIPPED", "DELIVERED", "COMPLETED").contains(status))) {
            return "PARTIALLY_SHIPPED";
        }
        if (statuses.stream().anyMatch(status -> Set.of("PROCESSING", "READY_TO_SHIP").contains(status))) {
            return "PROCESSING";
        }
        return "CONFIRMED";
    }

    private String json(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (JacksonException ex) { throw new IllegalArgumentException("Snapshot is not serializable", ex); }
    }

    private <T> T map(String value, Class<T> type) {
        try { return mapper.readValue(value, type); }
        catch (JacksonException ex) { throw new IllegalStateException("Invalid JSON snapshot", ex); }
    }

    private <T> T map(String value, TypeReference<T> type) {
        try { return mapper.readValue(value, type); }
        catch (JacksonException ex) { throw new IllegalStateException("Invalid JSON snapshot", ex); }
    }

    private static Object[] prepend(Object first, List<Object> rest) {
        List<Object> values = new ArrayList<>(rest.size() + 1);
        values.add(first);
        values.addAll(rest);
        return values.toArray();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column).toInstant();
    }

    private static Instant nullableInstant(ResultSet rs, String column) throws SQLException {
        var value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static java.sql.Timestamp timestamp(Instant value) {
        return value == null ? null : java.sql.Timestamp.from(value);
    }

    private static String nullable(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    public record ShopOrderStateRow(UUID id, UUID orderId, UUID shopId, String status,
                                    long shippingFeeMinor, UUID buyerId, String orderStatus) { }
    public record ShipmentStateRow(UUID id, UUID shopOrderId, String status) { }
    public record OriginConfiguration(String carrierCode, Map<String, Object> snapshot) { }
    public record AggregateResult(UUID buyerId, String previousStatus, String status, long grandTotalMinor) { }
    private record AggregateOrderRow(UUID id, UUID buyerId, String status) { }
    private record Totals(long items, long shipping, long discount) { }
    private record ShopOrderDetailRow(
            UUID id, UUID orderId, String orderNumber, UUID shopId, String shopOrderNumber,
            String status, UUID buyerId, PaymentMethod paymentMethod, String currency,
            RecipientSnapshot recipient, long itemsSubtotalMinor, long shippingFeeMinor,
            long discountTotalMinor, long totalMinor, String buyerNote, String sellerNote,
            Instant placedAt, Instant confirmedAt, Instant cancelledAt, Instant completedAt, ShippingPlan shippingPlan) {
        ShopOrderDetailResponse response(List<OrderItemResponse> items, ShipmentResponse shipment) {
            return new ShopOrderDetailResponse(id, orderId, orderNumber, shopId, shopOrderNumber, status,
                    buyerId, paymentMethod, currency, recipient, itemsSubtotalMinor, shippingFeeMinor,
                    discountTotalMinor, totalMinor, buyerNote, sellerNote, placedAt, confirmedAt,
                    cancelledAt, completedAt, items, shipment, shippingPlan);
        }
    }
    private record ShipmentRow(
            UUID id, String carrierCode, String serviceCode, String trackingNumber,
            Map<String, Object> origin, RecipientSnapshot destination, long shippingFeeMinor,
            String status, Instant shippedAt, Instant estimatedDeliveryAt, Instant deliveredAt,
            Instant createdAt, Instant updatedAt) {
        ShipmentResponse response(List<ShipmentEventResponse> events) {
            return new ShipmentResponse(id, carrierCode, serviceCode, trackingNumber, origin, destination,
                    shippingFeeMinor, status, shippedAt, estimatedDeliveryAt, deliveredAt,
                    createdAt, updatedAt, events);
        }
    }
}
