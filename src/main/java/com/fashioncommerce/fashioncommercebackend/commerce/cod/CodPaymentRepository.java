package com.fashioncommerce.fashioncommercebackend.commerce.cod;

import com.fashioncommerce.fashioncommercebackend.commerce.cod.CodPaymentDtos.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;

@Repository
public class CodPaymentRepository {
    private final JdbcTemplate jdbc;

    public CodPaymentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** shopId null lists every shop; only platform operations/finance services pass null. */
    public List<CodCollectionSummaryResponse> summaries(
            UUID shopId, String status, int limitPlusOne, int offset) {
        String filter = (shopId == null ? "" : " and c.shop_id=?") + (status == null ? "" : " and c.status=?");
        List<Object> args = new ArrayList<>();
        if (shopId != null) args.add(shopId);
        if (status != null) args.add(status);
        args.add(limitPlusOne);
        args.add(offset);
        return jdbc.query("""
                select c.id,c.payment_intent_id,c.order_id,o.order_number,c.shop_order_id,
                       so.shop_order_number,so.status shop_order_status,c.status,
                       c.expected_amount_minor,c.collected_amount_minor,pi.currency,
                       pi.status payment_status,c.collected_at,c.reconciled_at,c.updated_at
                from cod_collections c
                join payment_intents pi on pi.id=c.payment_intent_id
                join orders o on o.id=c.order_id
                join shop_orders so on so.id=c.shop_order_id
                where true""" + filter + " " + """
                order by c.updated_at desc,c.id desc limit ? offset ?
                """, this::mapSummary, args.toArray());
    }

    public Optional<CodCollectionResponse> collection(UUID shopId, UUID collectionId) {
        return baseCollection(shopId, collectionId).map(row -> row.response(events(row.id())));
    }

    public Optional<CodCollectionResponse> collection(UUID collectionId) {
        return baseCollection(null, collectionId).map(row -> row.response(events(row.id())));
    }

    public Optional<CodCollectionState> forUpdate(UUID shopId, UUID collectionId) {
        return lock("c.id=? and c.shop_id=?", collectionId, shopId);
    }

    public Optional<CodCollectionState> forUpdate(UUID collectionId) {
        return lock("c.id=?", collectionId);
    }

    public Optional<CodCollectionState> forUpdateByShopOrder(UUID shopOrderId) {
        return lock("c.shop_order_id=?", shopOrderId);
    }

    private Optional<CodCollectionState> lock(String where, Object... args) {
        return jdbc.query("""
                select c.id,c.payment_intent_id,c.order_id,c.shop_order_id,c.shop_id,c.status,
                       c.expected_amount_minor,c.collected_amount_minor,c.collection_reference,
                       c.failure_reason,c.reconciliation_reference,c.collected_at,c.reconciled_at,c.created_at,
                       c.version,so.status shop_order_status,
                       pi.status payment_status
                from cod_collections c
                join shop_orders so on so.id=c.shop_order_id
                join payment_intents pi on pi.id=c.payment_intent_id
                """ + " where " + where + " for update of c,pi", (rs, row) -> new CodCollectionState(
                rs.getObject("id", UUID.class), rs.getObject("payment_intent_id", UUID.class),
                rs.getObject("order_id", UUID.class), rs.getObject("shop_order_id", UUID.class),
                rs.getObject("shop_id", UUID.class), rs.getString("status"),
                rs.getLong("expected_amount_minor"), nullableLong(rs, "collected_amount_minor"),
                rs.getString("collection_reference"), rs.getString("failure_reason"),
                rs.getString("reconciliation_reference"), nullableInstant(rs, "collected_at"),
                nullableInstant(rs, "reconciled_at"),
                instant(rs, "created_at"), rs.getLong("version"),
                rs.getString("shop_order_status"), rs.getString("payment_status")),
                args).stream().findFirst();
    }

    public void markCollected(CodCollectionState state, long amount, String reference,
                              UUID actor, Instant occurredAt, String note) {
        updateOne("""
                update cod_collections set status='COLLECTED',collected_amount_minor=?,
                    collection_reference=?,failure_reason=null,collected_at=?,collected_by=?,
                    version=version+1 where id=? and version=?
                """, amount, clean(reference), timestamp(occurredAt), actor, state.id(), state.version());
        event(state.id(), state.status(), "COLLECTED", actor, amount, reference, note, occurredAt);
        synchronizePayment(state.paymentId());
    }

    public void markFailed(CodCollectionState state, String reason, UUID actor, Instant occurredAt) {
        updateOne("""
                update cod_collections set status='COLLECTION_FAILED',collected_amount_minor=null,
                    collection_reference=null,failure_reason=?,collected_at=null,collected_by=null,
                    version=version+1 where id=? and version=?
                """, clean(reason), state.id(), state.version());
        event(state.id(), state.status(), "COLLECTION_FAILED", actor, null, null, reason, occurredAt);
        synchronizePayment(state.paymentId());
    }

    public void reconcile(CodCollectionState state, String reference, UUID actor,
                          Instant occurredAt, String note) {
        updateOne("""
                update cod_collections set status='RECONCILED',reconciled_at=?,reconciled_by=?,
                    reconciliation_reference=?,reconciliation_note=?,version=version+1
                where id=? and version=?
                """, timestamp(occurredAt), actor, clean(reference), nullable(note),
                state.id(), state.version());
        event(state.id(), state.status(), "RECONCILED", actor, state.collectedAmountMinor(),
                reference, note, occurredAt);
        synchronizePayment(state.paymentId());
    }

    public void synchronizePayment(UUID paymentId) {
        List<String> statuses = jdbc.queryForList("""
                select status from cod_collections where payment_intent_id=? order by id
                """, String.class, paymentId);
        List<String> active = statuses.stream().filter(status -> !"CANCELLED".equals(status)).toList();
        String paymentStatus = aggregatePaymentStatus(active);
        jdbc.update("""
                update payment_intents set status=?,
                    paid_at=case when ?='PAID' then coalesce(paid_at,now()) else null end
                where id=? and method='COD'
                """, paymentStatus, paymentStatus, paymentId);
    }

    static String aggregatePaymentStatus(List<String> activeStatuses) {
        if (activeStatuses.isEmpty()) return "CANCELLED";
        if (activeStatuses.stream().allMatch(status -> Set.of("COLLECTED", "RECONCILED").contains(status))) {
            return "PAID";
        }
        if (activeStatuses.stream().allMatch("COLLECTION_FAILED"::equals)) return "FAILED";
        return "AWAITING_COLLECTION";
    }

    private Optional<CodCollectionRow> baseCollection(UUID shopId, UUID collectionId) {
        return jdbc.query("""
                select c.id,c.payment_intent_id,c.order_id,o.order_number,c.shop_order_id,
                       so.shop_order_number,c.shop_id,c.status,c.expected_amount_minor,
                       c.collected_amount_minor,pi.currency,pi.status payment_status,
                       c.collection_reference,c.failure_reason,c.collected_at,c.collected_by,
                       c.reconciled_at,c.reconciled_by,c.reconciliation_reference,
                       c.reconciliation_note,c.version,c.created_at,c.updated_at
                from cod_collections c
                join payment_intents pi on pi.id=c.payment_intent_id
                join orders o on o.id=c.order_id
                join shop_orders so on so.id=c.shop_order_id
                where c.id=?""" + (shopId == null ? "" : " and c.shop_id=?"), this::mapRow,
                shopId == null ? new Object[]{collectionId} : new Object[]{collectionId, shopId})
                .stream().findFirst();
    }

    private List<CodCollectionEventResponse> events(UUID collectionId) {
        return jdbc.query("""
                select id,from_status,to_status,actor_user_id,amount_minor,reference,reason,
                       occurred_at,created_at from cod_collection_events
                where cod_collection_id=? order by occurred_at,created_at,id
                """, (rs, row) -> new CodCollectionEventResponse(rs.getObject("id", UUID.class),
                rs.getString("from_status"), rs.getString("to_status"),
                rs.getObject("actor_user_id", UUID.class), nullableLong(rs, "amount_minor"),
                rs.getString("reference"), rs.getString("reason"), instant(rs, "occurred_at"),
                instant(rs, "created_at")), collectionId);
    }

    private void event(UUID collectionId, String from, String to, UUID actor, Long amount,
                       String reference, String reason, Instant occurredAt) {
        jdbc.update("""
                insert into cod_collection_events
                    (id,cod_collection_id,from_status,to_status,actor_user_id,amount_minor,
                     reference,reason,occurred_at)
                values (?,?,?,?,?,?,?,?,?)
                """, UUID.randomUUID(), collectionId, from, to, actor, amount,
                nullable(reference), nullable(reason), timestamp(occurredAt));
    }

    private void updateOne(String sql, Object... args) {
        if (jdbc.update(sql, args) != 1) throw new IllegalStateException("COD collection state changed concurrently");
    }

    private CodCollectionSummaryResponse mapSummary(ResultSet rs, int row) throws SQLException {
        return new CodCollectionSummaryResponse(rs.getObject("id", UUID.class),
                rs.getObject("payment_intent_id", UUID.class), rs.getObject("order_id", UUID.class),
                rs.getString("order_number"), rs.getObject("shop_order_id", UUID.class),
                rs.getString("shop_order_number"), rs.getString("shop_order_status"), rs.getString("status"),
                rs.getLong("expected_amount_minor"), nullableLong(rs, "collected_amount_minor"),
                rs.getString("currency"), rs.getString("payment_status"), nullableInstant(rs, "collected_at"),
                nullableInstant(rs, "reconciled_at"), instant(rs, "updated_at"));
    }

    private CodCollectionRow mapRow(ResultSet rs, int row) throws SQLException {
        return new CodCollectionRow(rs.getObject("id", UUID.class),
                rs.getObject("payment_intent_id", UUID.class), rs.getObject("order_id", UUID.class),
                rs.getString("order_number"), rs.getObject("shop_order_id", UUID.class),
                rs.getString("shop_order_number"), rs.getObject("shop_id", UUID.class),
                rs.getString("status"), rs.getLong("expected_amount_minor"),
                nullableLong(rs, "collected_amount_minor"), rs.getString("currency"),
                rs.getString("payment_status"), rs.getString("collection_reference"),
                rs.getString("failure_reason"), nullableInstant(rs, "collected_at"),
                rs.getObject("collected_by", UUID.class), nullableInstant(rs, "reconciled_at"),
                rs.getObject("reconciled_by", UUID.class), rs.getString("reconciliation_reference"),
                rs.getString("reconciliation_note"), rs.getLong("version"), instant(rs, "created_at"),
                instant(rs, "updated_at"));
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column).toInstant();
    }

    private static Instant nullableInstant(ResultSet rs, String column) throws SQLException {
        var value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static java.sql.Timestamp timestamp(Instant value) {
        return java.sql.Timestamp.from(value);
    }

    private static String clean(String value) { return value.strip(); }

    private static String nullable(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    public record CodCollectionState(
            UUID id, UUID paymentId, UUID orderId, UUID shopOrderId, UUID shopId,
            String status, long expectedAmountMinor, Long collectedAmountMinor,
            String collectionReference, String failureReason, String reconciliationReference,
            Instant collectedAt, Instant reconciledAt, Instant createdAt, long version,
            String shopOrderStatus, String paymentStatus) { }

    private record CodCollectionRow(
            UUID id, UUID paymentId, UUID orderId, String orderNumber,
            UUID shopOrderId, String shopOrderNumber, UUID shopId,
            String status, long expectedAmountMinor, Long collectedAmountMinor,
            String currency, String paymentStatus, String collectionReference,
            String failureReason, Instant collectedAt, UUID collectedBy,
            Instant reconciledAt, UUID reconciledBy, String reconciliationReference,
            String reconciliationNote, long version, Instant createdAt, Instant updatedAt) {
        CodCollectionResponse response(List<CodCollectionEventResponse> events) {
            return new CodCollectionResponse(id, paymentId, orderId, orderNumber, shopOrderId,
                    shopOrderNumber, shopId, status, expectedAmountMinor, collectedAmountMinor,
                    currency, paymentStatus, collectionReference, failureReason, collectedAt,
                    collectedBy, reconciledAt, reconciledBy, reconciliationReference,
                    reconciliationNote, version, createdAt, updatedAt, events);
        }
    }
}
