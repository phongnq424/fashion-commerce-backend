package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.ShipmentEventResponse;
import com.fashioncommerce.fashioncommercebackend.commerce.shipping.ShippingDtos.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@Repository
public class ShippingRepository {
    private static final String SHIPMENT_COLUMNS = """
            sh.id,sh.shop_order_id,so.shop_id,so.order_id,sh.status,sh.provider_mode,sh.request_state,
            sh.tracking_number,sh.client_order_code,sh.carrier_code,sh.booking_attempt,
            sh.last_provider_status,sh.last_provider_error,sh.provider_fee_minor,sh.parcel_snapshot::text
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public ShippingRepository(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    // ---- shipment records -------------------------------------------------------------------

    public Optional<ShipmentRecord> byShopOrderForUpdate(UUID shopOrderId) {
        return jdbc.query("select " + SHIPMENT_COLUMNS + """
                from shipments sh join shop_orders so on so.id=sh.shop_order_id
                where sh.shop_order_id=? for update of sh
                """, this::mapRecord, shopOrderId).stream().findFirst();
    }

    public Optional<ShipmentRecord> byId(UUID shipmentId, boolean lock) {
        return jdbc.query("select " + SHIPMENT_COLUMNS + """
                from shipments sh join shop_orders so on so.id=sh.shop_order_id where sh.id=?
                """ + (lock ? " for update of sh" : ""), this::mapRecord, shipmentId).stream().findFirst();
    }

    public Optional<ShipmentRecord> byShopOrder(UUID shopId, UUID shopOrderId) {
        return jdbc.query("select " + SHIPMENT_COLUMNS + """
                from shipments sh join shop_orders so on so.id=sh.shop_order_id
                where so.shop_id=? and sh.shop_order_id=?
                """, this::mapRecord, shopId, shopOrderId).stream().findFirst();
    }

    public Optional<UUID> idByTracking(String mode, String trackingNumber) {
        return jdbc.query("select id from shipments where provider_mode=? and tracking_number=?",
                (rs, row) -> rs.getObject(1, UUID.class), mode, trackingNumber).stream().findFirst();
    }

    public void insertReservation(UUID id, UUID shopOrderId, String carrierCode, Map<String, Object> origin,
                                  Object destination, long feeMinor, String mode, String clientOrderCode) {
        jdbc.update("""
                insert into shipments(id,shop_order_id,carrier_code,origin_snapshot,destination_snapshot,
                    shipping_fee_minor,status,provider_mode,client_order_code,request_state,booking_attempt)
                values (?,?,?,?::jsonb,?::jsonb,?,'REQUESTED',?,?,'PENDING',1)
                """, id, shopOrderId, carrierCode, mapper.writeValueAsString(origin),
                mapper.writeValueAsString(destination), feeMinor, mode, clientOrderCode);
    }

    /** Re-opens a cancelled or definitively rejected booking with a new attempt number and code. */
    public void reopenForNewAttempt(UUID id, String carrierCode, Map<String, Object> origin, Object destination,
                                    String mode, int attempt, String clientOrderCode) {
        jdbc.update("""
                update shipments set carrier_code=?,origin_snapshot=?::jsonb,destination_snapshot=?::jsonb,
                    provider_mode=?,booking_attempt=?,client_order_code=?,request_state='PENDING',
                    status='REQUESTED',tracking_number=null,provider_fee_minor=null,last_provider_status=null,
                    last_provider_error=null,estimated_delivery_at=null,shipped_at=null,delivered_at=null
                where id=?
                """, carrierCode, mapper.writeValueAsString(origin), mapper.writeValueAsString(destination),
                mode, attempt, clientOrderCode, id);
    }

    public void saveParcel(UUID id, ParcelRequest request) {
        jdbc.update("update shipments set parcel_snapshot=?::jsonb where id=?",
                mapper.writeValueAsString(request), id);
    }

    public void markPending(UUID id) {
        jdbc.update("update shipments set request_state='PENDING',last_provider_error=null where id=?", id);
    }

    public boolean confirmBooking(UUID id, ShippingProvider.Booking booking) {
        return jdbc.update("""
                update shipments set tracking_number=?,provider_fee_minor=?,estimated_delivery_at=?,
                    last_provider_status=?,last_provider_error=null,status='CREATED',request_state='CONFIRMED'
                where id=? and request_state in ('PENDING','UNCERTAIN')
                """, booking.trackingNumber(), booking.feeMinor(), timestamp(booking.estimatedDeliveryAt()),
                booking.providerStatus(), id) == 1;
    }

    public void markBookingProblem(UUID id, String requestState, String errorCode) {
        jdbc.update("""
                update shipments set request_state=?,last_provider_error=?
                where id=? and request_state in ('PENDING','UNCERTAIN')
                """, requestState, truncate(errorCode, 80), id);
    }

    public void bookingEvent(UUID shipmentId, String status, String description) {
        jdbc.update("""
                insert into shipment_events(id,shipment_id,status,description,occurred_at)
                values (?,?,?,?,now())
                """, UUID.randomUUID(), shipmentId, status, truncate(description, 500));
    }

    public void setLastProviderStatus(UUID shipmentId, String providerStatus) {
        jdbc.update("update shipments set last_provider_status=? where id=?", truncate(providerStatus, 80), shipmentId);
    }

    public void markShipped(UUID shipmentId, Instant at) {
        jdbc.update("update shipments set shipped_at=coalesce(shipped_at,?) where id=?", timestamp(at), shipmentId);
    }

    public List<PollTarget> pollTargets(int limit) {
        return jdbc.query("""
                select id,tracking_number,status from shipments
                where provider_mode='GHN_STAGING' and request_state='CONFIRMED' and tracking_number is not null
                  and status not in ('DELIVERED','RETURNED','CANCELLED')
                order by updated_at limit ?
                """, (rs, row) -> new PollTarget(rs.getObject("id", UUID.class),
                rs.getString("tracking_number"), rs.getString("status")), limit);
    }

    // ---- idempotent event inbox --------------------------------------------------------------

    /** Returns false when the same (source, externalKey) was already received. */
    public boolean recordInbox(UUID shipmentId, String source, String externalKey, String providerStatus,
                               Instant occurredAt) {
        return jdbc.update("""
                insert into shipping_event_inbox(shipment_id,source,external_key,provider_status,occurred_at)
                values(?,?,?,?,?) on conflict(source,external_key) do nothing
                """, shipmentId, source, truncate(externalKey, 200), truncate(providerStatus, 80),
                timestamp(occurredAt)) == 1;
    }

    public void markInbox(String source, String externalKey, String outcome) {
        jdbc.update("update shipping_event_inbox set outcome=?,processed_at=now() where source=? and external_key=?",
                outcome, source, truncate(externalKey, 200));
    }

    // ---- disputes --------------------------------------------------------------------------

    public UUID insertDispute(UUID shipmentId, UUID shopId, UUID actor, String reason) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into shipping_disputes(id,shipment_id,shop_id,reported_by,reason) values(?,?,?,?,?)",
                id, shipmentId, shopId, actor, reason);
        return id;
    }

    public boolean resolveDispute(UUID disputeId, UUID actor, String note) {
        return jdbc.update("""
                update shipping_disputes set status='RESOLVED',resolved_at=now(),resolved_by=?,resolution_note=?
                where id=? and status='OPEN'
                """, actor, note, disputeId) == 1;
    }

    public Optional<DisputeResponse> dispute(UUID disputeId) {
        return jdbc.query(DISPUTE_SELECT + " where d.id=?", this::mapDispute, disputeId).stream().findFirst();
    }

    public List<DisputeResponse> disputes(UUID shopId, String status, int limit, int offset) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" where true");
        if (shopId != null) { where.append(" and d.shop_id=?"); args.add(shopId); }
        if (status != null) { where.append(" and d.status=?"); args.add(status); }
        args.add(limit); args.add(offset);
        return jdbc.query(DISPUTE_SELECT + where + " order by d.created_at desc,d.id desc limit ? offset ?",
                this::mapDispute, args.toArray());
    }

    public List<DisputeResponse> disputesForShipment(UUID shipmentId) {
        return jdbc.query(DISPUTE_SELECT + " where d.shipment_id=? order by d.created_at desc",
                this::mapDispute, shipmentId);
    }

    private static final String DISPUTE_SELECT = """
            select d.id,d.shipment_id,sh.shop_order_id,so.shop_order_number,d.shop_id,d.reported_by,d.reason,
                   d.status,d.resolution_note,d.resolved_by,d.created_at,d.resolved_at
            from shipping_disputes d join shipments sh on sh.id=d.shipment_id
            join shop_orders so on so.id=sh.shop_order_id
            """;

    // ---- admin read models -----------------------------------------------------------------

    private static final String ADMIN_SELECT = """
            select sh.id,sh.shop_order_id,so.shop_order_number,so.shop_id,s.name shop_name,so.status shop_order_status,
                   o.payment_method,sh.carrier_code,sh.provider_mode,sh.request_state,sh.status,sh.tracking_number,
                   sh.last_provider_status,sh.last_provider_error,sh.provider_fee_minor,c.status cod_status,
                   (select count(*) from shipping_disputes d where d.shipment_id=sh.id and d.status='OPEN') open_disputes,
                   sh.delivered_at,sh.updated_at
            from shipments sh join shop_orders so on so.id=sh.shop_order_id
            join orders o on o.id=so.order_id join shops s on s.id=so.shop_id
            left join cod_collections c on c.shop_order_id=so.id
            """;

    public List<AdminShipmentSummary> adminShipments(String status, String mode, String query, int limit, int offset) {
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" where true");
        if (status != null) { where.append(" and sh.status=?"); args.add(status); }
        if (mode != null) { where.append(" and sh.provider_mode=?"); args.add(mode); }
        if (query != null) {
            where.append(" and (so.shop_order_number ilike ? or sh.tracking_number ilike ?)");
            args.add("%" + query + "%"); args.add("%" + query + "%");
        }
        args.add(limit); args.add(offset);
        return jdbc.query(ADMIN_SELECT + where + " order by sh.updated_at desc,sh.id desc limit ? offset ?",
                this::mapAdmin, args.toArray());
    }

    public Optional<AdminShipmentSummary> adminShipment(UUID shipmentId) {
        return jdbc.query(ADMIN_SELECT + " where sh.id=?", this::mapAdmin, shipmentId).stream().findFirst();
    }

    public List<ShipmentEventResponse> events(UUID shipmentId) {
        return jdbc.query("""
                select id,status,location,description,occurred_at,created_at from shipment_events
                where shipment_id=? order by occurred_at,created_at,id
                """, (rs, row) -> new ShipmentEventResponse(rs.getObject("id", UUID.class), rs.getString("status"),
                rs.getString("location"), rs.getString("description"), instant(rs, "occurred_at"),
                instant(rs, "created_at")), shipmentId);
    }

    public List<ShippingEventInboxResponse> inbox(UUID shipmentId) {
        return jdbc.query("""
                select id,source,external_key,provider_status,outcome,occurred_at,received_at,processed_at
                from shipping_event_inbox where shipment_id=? order by received_at desc,id limit 100
                """, (rs, row) -> new ShippingEventInboxResponse(rs.getObject("id", UUID.class),
                rs.getString("source"), rs.getString("external_key"), rs.getString("provider_status"),
                rs.getString("outcome"), instant(rs, "occurred_at"), instant(rs, "received_at"),
                instant(rs, "processed_at")), shipmentId);
    }

    // ---- mapping ---------------------------------------------------------------------------

    private ShipmentRecord mapRecord(ResultSet rs, int row) throws SQLException {
        long fee = rs.getLong("provider_fee_minor");
        Long providerFee = rs.wasNull() ? null : fee;
        return new ShipmentRecord(rs.getObject("id", UUID.class), rs.getObject("shop_order_id", UUID.class),
                rs.getObject("shop_id", UUID.class), rs.getObject("order_id", UUID.class), rs.getString("status"),
                rs.getString("provider_mode"), rs.getString("request_state"), rs.getString("tracking_number"),
                rs.getString("client_order_code"), rs.getString("carrier_code"), rs.getInt("booking_attempt"),
                rs.getString("last_provider_status"), rs.getString("last_provider_error"), providerFee,
                rs.getString("parcel_snapshot") == null ? null : mapper.readValue(rs.getString("parcel_snapshot"), ParcelRequest.class));
    }

    private AdminShipmentSummary mapAdmin(ResultSet rs, int row) throws SQLException {
        long fee = rs.getLong("provider_fee_minor");
        Long providerFee = rs.wasNull() ? null : fee;
        return new AdminShipmentSummary(rs.getObject("id", UUID.class), rs.getObject("shop_order_id", UUID.class),
                rs.getString("shop_order_number"), rs.getObject("shop_id", UUID.class), rs.getString("shop_name"),
                rs.getString("shop_order_status"), rs.getString("payment_method"), rs.getString("carrier_code"),
                rs.getString("provider_mode"), rs.getString("request_state"), rs.getString("status"),
                rs.getString("tracking_number"), rs.getString("last_provider_status"),
                rs.getString("last_provider_error"), providerFee, rs.getString("cod_status"),
                rs.getInt("open_disputes"), instant(rs, "delivered_at"), instant(rs, "updated_at"));
    }

    private DisputeResponse mapDispute(ResultSet rs, int row) throws SQLException {
        return new DisputeResponse(rs.getObject("id", UUID.class), rs.getObject("shipment_id", UUID.class),
                rs.getObject("shop_order_id", UUID.class), rs.getString("shop_order_number"),
                rs.getObject("shop_id", UUID.class), rs.getObject("reported_by", UUID.class), rs.getString("reason"),
                rs.getString("status"), rs.getString("resolution_note"), rs.getObject("resolved_by", UUID.class),
                instant(rs, "created_at"), instant(rs, "resolved_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static Timestamp timestamp(Instant value) { return value == null ? null : Timestamp.from(value); }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    public record ShipmentRecord(UUID id, UUID shopOrderId, UUID shopId, UUID orderId, String status,
                                 String mode, String requestState, String trackingNumber, String clientOrderCode,
                                 String carrierCode, int bookingAttempt, String lastProviderStatus,
                                 String lastProviderError, Long providerFeeMinor, ParcelRequest parcel) {
        public ShipmentRecord(UUID id, UUID shopOrderId, UUID shopId, UUID orderId, String status,
                String mode, String requestState, String trackingNumber, String clientOrderCode,
                String carrierCode, int bookingAttempt, String lastProviderStatus,
                String lastProviderError, Long providerFeeMinor) {
            this(id, shopOrderId, shopId, orderId, status, mode, requestState, trackingNumber, clientOrderCode,
                    carrierCode, bookingAttempt, lastProviderStatus, lastProviderError, providerFeeMinor, null);
        }
        public boolean confirmed() { return "CONFIRMED".equals(requestState); }
    }

    public record PollTarget(UUID id, String trackingNumber, String status) { }
}
