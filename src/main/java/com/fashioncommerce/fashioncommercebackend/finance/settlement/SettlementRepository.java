package com.fashioncommerce.fashioncommercebackend.finance.settlement;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;

@Repository
public class SettlementRepository {
    private final JdbcTemplate jdbc;

    public SettlementRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Every release condition in one place; used both to find candidates and to re-check under lock.
     * The claim deadline is the one stored on the shop order at delivery, never recomputed from shop settings.
     */
    private String eligibility() {
        return """
                from shop_orders so
                join orders o on o.id=so.order_id
                left join cod_collections c on c.shop_order_id=so.id and c.status='RECONCILED'
                left join payment_intents p on p.order_id=o.id and p.method='VIETQR' and p.status='PAID'
                left join vietqr_payment_requests q on q.payment_intent_id=p.id
                join shipments sh on sh.shop_order_id=so.id and sh.status='DELIVERED' and sh.delivered_at is not null
                where so.status='COMPLETED'
                  and ((o.payment_method='COD' and c.id is not null) or (o.payment_method='VIETQR' and p.id is not null))
                  and (so.buyer_received_confirmed_at is not null
                       or (so.claim_deadline_at is not null and so.claim_deadline_at <= now()))
                  and not exists(select 1 from seller_settlement_releases r where r.shop_order_id=so.id)
                  and not exists(select 1 from return_requests rr where rr.shop_order_id=so.id
                                 and rr.status in ('REQUESTED','APPROVED','RETURNING','RECEIVED'))
                  and not exists(select 1 from shipping_disputes d where d.shipment_id=sh.id and d.status='OPEN')
                  and not exists(select 1 from vietqr_payment_cases vc where vc.payment_intent_id=p.id and vc.status='OPEN'
                                 and (vc.shop_order_id is null or vc.shop_order_id=so.id))
                """;
    }

    private static final String COLUMNS = """
            select so.id shop_order_id,so.shop_id,c.id cod_collection_id,
                   coalesce(c.collected_amount_minor,so.total_minor) collected_amount_minor,sh.provider_mode,
                   coalesce(p.id,c.payment_intent_id) payment_intent_id,coalesce(q.environment='SANDBOX',false) simulated_payment,
                   so.buyer_received_confirmed_at is not null buyer_confirmed,
                   (select coalesce(sum(rf.amount_minor),0) from refunds rf
                    where rf.shop_order_id=so.id and rf.status='SUCCEEDED') refunded
            """;

    public List<Candidate> candidates(int limit) {
        return jdbc.query(COLUMNS + eligibility() + " order by so.updated_at limit ?", this::mapCandidate, limit);
    }

    public Optional<Candidate> lockEligible(UUID shopOrderId) {
        return jdbc.query(COLUMNS + eligibility() + " and so.id=? for update of so", this::mapCandidate, shopOrderId)
                .stream().findFirst();
    }

    /** Returns false if this shop order or COD collection was already released (exactly-once guard). */
    public boolean insertRelease(Candidate candidate, String ledgerMode) {
        long refunded = Math.min(candidate.refundedMinor(), candidate.collectedMinor());
        return jdbc.update("""
                insert into seller_settlement_releases(shop_id,shop_order_id,cod_collection_id,provider_mode,
                    ledger_mode,collected_minor,refunded_minor,release_reason,payment_intent_id)
                values (?,?,?,?,?,?,?,?,?) on conflict do nothing
                """, candidate.shopId(), candidate.shopOrderId(), candidate.codCollectionId(), candidate.providerMode(),
                ledgerMode, candidate.collectedMinor(), refunded,
                candidate.buyerConfirmed() ? "BUYER_CONFIRMED" : "CLAIM_WINDOW_EXPIRED",candidate.paymentIntentId()) == 1;
    }

    /** Earlier demo releases, including prepaid QR orders without a COD collection, awaiting ledger credit. */
    public List<SimulatedRelease> simulatedReleases(int limit) {
        return jdbc.query("""
                select shop_id,shop_order_id,cod_collection_id from seller_settlement_releases
                where ledger_mode='SANDBOX_SIMULATED' order by released_at,id limit ?
                """, (rs, row) -> new SimulatedRelease(rs.getObject("shop_id", UUID.class),
                rs.getObject("shop_order_id", UUID.class), rs.getObject("cod_collection_id", UUID.class)), limit);
    }

    /** Flips one simulated release to LEDGER; returns false if another run already did (exactly-once guard). */
    public boolean markPosted(UUID shopOrderId) {
        return jdbc.update("""
                update seller_settlement_releases set ledger_mode='LEDGER'
                where shop_order_id=? and ledger_mode='SANDBOX_SIMULATED'
                """, shopOrderId) == 1;
    }

    public List<ReleaseResponse> releases(UUID shopId, int limit, int offset) {
        List<Object> args = new ArrayList<>();
        String where = "";
        if (shopId != null) { where = " where r.shop_id=?"; args.add(shopId); }
        args.add(limit); args.add(offset);
        return jdbc.query("""
                select r.id,r.shop_id,s.name shop_name,r.shop_order_id,so.shop_order_number,r.cod_collection_id,
                       r.provider_mode,r.ledger_mode,r.collected_minor,r.refunded_minor,r.release_reason,r.released_at
                from seller_settlement_releases r join shops s on s.id=r.shop_id
                join shop_orders so on so.id=r.shop_order_id
                """ + where + " order by r.released_at desc,r.id desc limit ? offset ?",
                (rs, row) -> new ReleaseResponse(rs.getObject("id", UUID.class), rs.getObject("shop_id", UUID.class),
                        rs.getString("shop_name"), rs.getObject("shop_order_id", UUID.class),
                        rs.getString("shop_order_number"), rs.getObject("cod_collection_id", UUID.class),
                        rs.getString("provider_mode"), rs.getString("ledger_mode"), rs.getLong("collected_minor"),
                        rs.getLong("refunded_minor"), rs.getLong("collected_minor") - rs.getLong("refunded_minor"),
                        rs.getString("release_reason"), rs.getTimestamp("released_at").toInstant()),
                args.toArray());
    }

    public Optional<UUID> shopOwner(UUID shopId) {
        return jdbc.queryForList("select owner_user_id from shops where id=?", UUID.class, shopId).stream().findFirst();
    }

    private Candidate mapCandidate(ResultSet rs, int row) throws SQLException {
        String mode = rs.getString("provider_mode");
        return new Candidate(rs.getObject("shop_order_id", UUID.class), rs.getObject("shop_id", UUID.class),
                rs.getObject("cod_collection_id", UUID.class), rs.getLong("collected_amount_minor"), mode,
                true, rs.getBoolean("buyer_confirmed"), rs.getLong("refunded"),rs.getObject("payment_intent_id",UUID.class),rs.getBoolean("simulated_payment"));
    }

    public record Candidate(UUID shopOrderId, UUID shopId, UUID codCollectionId, long collectedMinor,
                            String providerMode, boolean sandbox, boolean buyerConfirmed, long refundedMinor,
                            UUID paymentIntentId,boolean simulatedPayment) {
        public Candidate(UUID shopOrderId,UUID shopId,UUID codCollectionId,long collectedMinor,String providerMode,
                         boolean sandbox,boolean buyerConfirmed,long refundedMinor) {
            this(shopOrderId,shopId,codCollectionId,collectedMinor,providerMode,sandbox,buyerConfirmed,refundedMinor,null,false);
        }
    }

    public record SimulatedRelease(UUID shopId, UUID shopOrderId, UUID codCollectionId) { }

    public record ReleaseResponse(UUID id, UUID shopId, String shopName, UUID shopOrderId, String shopOrderNumber,
                                  UUID codCollectionId, String providerMode, String ledgerMode, long collectedMinor,
                                  long refundedMinor, long netMinor, String releaseReason, Instant releasedAt) { }
}
