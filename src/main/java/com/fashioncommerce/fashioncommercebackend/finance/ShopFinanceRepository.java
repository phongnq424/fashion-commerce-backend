package com.fashioncommerce.fashioncommercebackend.finance;

import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankSnapshot;
import com.fashioncommerce.fashioncommercebackend.finance.bank.VietnamBanks;
import com.fashioncommerce.fashioncommercebackend.finance.FinanceDtos.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.*;
import java.time.*;
import java.util.*;

@Repository
public class ShopFinanceRepository {
    private final JdbcTemplate jdbc;
    public ShopFinanceRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public boolean shopExists(UUID shopId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from shops where id=?)",
                Boolean.class, shopId));
    }

    /** Succeeded refunds of one shop order, oldest first, so a settlement can catch up unposted ones. */
    public List<SucceededRefund> succeededRefunds(UUID shopOrderId) {
        return jdbc.query("""
                select id,amount_minor,coalesce(processed_at,updated_at) processed_at from refunds
                where shop_order_id=? and status='SUCCEEDED' order by coalesce(processed_at,updated_at),id
                """, (rs, row) -> new SucceededRefund(rs.getObject("id", UUID.class), rs.getLong("amount_minor"),
                rs.getTimestamp("processed_at").toInstant()), shopOrderId);
    }

    public record SucceededRefund(UUID id, long amountMinor, Instant processedAt) { }

    public void ensureShop(UUID shopId) {
        jdbc.update("insert into shop_finance_settings(shop_id) select id from shops where id=? on conflict do nothing", shopId);
        jdbc.update("insert into shop_finance_accounts(shop_id) select id from shops where id=? on conflict do nothing", shopId);
    }

    public Optional<FinanceSettingsResponse> settings(UUID shopId) {
        ensureShop(shopId);
        return jdbc.query("""
                select shop_id,platform_fee_rate_bp,minimum_payout_minor,version,updated_at
                from shop_finance_settings where shop_id=?
                """, this::mapSettings, shopId).stream().findFirst();
    }

    public Optional<SettingsState> lockSettings(UUID shopId) {
        ensureShop(shopId);
        return jdbc.query("""
                select shop_id,platform_fee_rate_bp,minimum_payout_minor,version
                from shop_finance_settings where shop_id=? for update
                """, (rs, row) -> new SettingsState(rs.getObject("shop_id", UUID.class),
                rs.getInt("platform_fee_rate_bp"), rs.getLong("minimum_payout_minor"),
                rs.getLong("version")), shopId).stream().findFirst();
    }

    public boolean updateSettings(UUID shopId, int feeRateBp, long minimumPayout, long version, UUID actor) {
        return jdbc.update("""
                update shop_finance_settings set platform_fee_rate_bp=?,minimum_payout_minor=?,
                    updated_by=?,version=version+1 where shop_id=? and version=?
                """, feeRateBp, minimumPayout, actor, shopId, version) == 1;
    }

    public FinanceAccountResponse account(UUID shopId) {
        ensureShop(shopId);
        return jdbc.query("""
                select shop_id,currency,available_balance_minor,pending_payout_minor,
                       paid_out_minor,version,updated_at from shop_finance_accounts where shop_id=?
                """, this::mapAccount, shopId).stream().findFirst().orElseThrow();
    }

    public void settleCod(UUID shopId, UUID shopOrderId, UUID collectionId, UUID actor, Instant occurredAt) {
        ensureSettlement(shopId, shopOrderId, collectionId);
        SettlementState settlement = lockSettlement(shopOrderId);
        if (!shopId.equals(settlement.shopId())) throw new IllegalStateException("Settlement shop mismatch");
        if (!"PENDING_RECONCILIATION".equals(settlement.status())) return;
        AccountState account = lockAccount(shopId);
        account = post(account, "SALE_CREDIT", settlement.grossSalesMinor(), "SETTLEMENT", settlement.id(),
                "Gross COD sale credited after reconciliation", actor, occurredAt);
        account = post(account, "PLATFORM_FEE", -settlement.platformFeeMinor(), "SETTLEMENT", settlement.id(),
                "Platform fee charged at " + settlement.feeRateBp() + " bp", actor, occurredAt);
        if (settlement.carrierFeeMinor() > 0) {
            account = post(account, "SHIPPING_FEE", -settlement.carrierFeeMinor(), "SETTLEMENT", settlement.id(),
                    "Carrier cost deducted; buyer shipping payment stays fixed", actor, occurredAt);
        }
        String status = refundStatus(settlement.feeBaseMinor(), settlement.refundedMinor());
        if (jdbc.update("""
                update shop_finance_settlements set cod_collection_id=?,status=?,settled_at=?
                where id=? and status='PENDING_RECONCILIATION'
                """, collectionId, status, timestamp(occurredAt), settlement.id()) != 1) {
            throw new IllegalStateException("Settlement state changed concurrently");
        }
    }

    public void recordRefund(UUID shopId, UUID shopOrderId, UUID refundId, long amount,
                             UUID actor, Instant occurredAt) {
        ensureSettlement(shopId, shopOrderId, null);
        SettlementState settlement = lockSettlement(shopOrderId);
        if (hasEntry("REFUND_DEBIT", refundId)) return;
        long refunded = Math.addExact(settlement.refundedMinor(), amount);
        if (refunded > settlement.feeBaseMinor()) {
            throw new IllegalStateException("Refund exceeds settlement fee base");
        }
        // Rounding each partial refund independently can leave a few minor units behind.
        // The final refund therefore reverses the exact remaining fee snapshot.
        long feeReversal = refundFeeReversal(amount, refunded, settlement.feeBaseMinor(),
                settlement.feeRateBp(), settlement.platformFeeMinor(), settlement.feeReversedMinor());
        if (Math.addExact(settlement.feeReversedMinor(), feeReversal) > settlement.platformFeeMinor()) {
            feeReversal = settlement.platformFeeMinor() - settlement.feeReversedMinor();
        }
        AccountState account = lockAccount(shopId);
        account = post(account, "REFUND_DEBIT", -amount, "REFUND", refundId,
                "Buyer refund deducted from shop balance", actor, occurredAt);
        post(account, "FEE_REVERSAL", feeReversal, "REFUND", refundId,
                "Platform fee reversed for refunded merchandise", actor, occurredAt);
        long reversed = settlement.feeReversedMinor() + feeReversal;
        String status = "PENDING_RECONCILIATION".equals(settlement.status())
                ? settlement.status() : refundStatus(settlement.feeBaseMinor(), refunded);
        if (jdbc.update("""
                update shop_finance_settlements set refunded_minor=?,fee_reversed_minor=?,status=? where id=?
                """, refunded, reversed, status, settlement.id()) != 1) {
            throw new IllegalStateException("Settlement refund update failed");
        }
    }

    public List<FinanceEntryResponse> entries(UUID shopId, String type, int limit, int offset) {
        String filter = type == null ? "" : " and entry_type=?";
        List<Object> args = new ArrayList<>(List.of(shopId));
        if (type != null) args.add(type);
        args.add(limit); args.add(offset);
        return jdbc.query("""
                select id,entry_type,amount_minor,balance_after_minor,currency,reference_type,
                       reference_id,description,occurred_at from shop_finance_entries
                where shop_id=?""" + filter + " order by occurred_at desc,id desc limit ? offset ?",
                this::mapEntry, args.toArray());
    }

    public List<SettlementResponse> settlements(UUID shopId, int limit, int offset) {
        return jdbc.query("""
                select id,shop_order_id,cod_collection_id,currency,gross_sales_minor,fee_base_minor,
                       platform_fee_rate_bp,platform_fee_minor,refunded_minor,fee_reversed_minor,carrier_fee_minor,
                       status,settled_at from shop_finance_settlements
                where shop_id=? order by created_at desc,id desc limit ? offset ?
                """, this::mapSettlement, shopId, limit, offset);
    }

    public PayoutResponse createPayout(UUID actor, UUID shopId, String idempotencyKey, long amount, String note,
                                       BankSnapshot bank) {
        ensureShop(shopId);
        Optional<PayoutResponse> existing = payoutByKey(shopId, idempotencyKey);
        if (existing.isPresent()) {
            PayoutResponse payout = existing.get();
            if (payout.amountMinor() != amount) throw new FinanceRuleException("PAYOUT_IDEMPOTENCY_CONFLICT");
            return payout;
        }
        SettingsState settings = lockSettings(shopId).orElseThrow();
        AccountState account = lockAccount(shopId);
        existing = payoutByKey(shopId, idempotencyKey);
        if (existing.isPresent()) {
            PayoutResponse payout = existing.get();
            if (payout.amountMinor() != amount) throw new FinanceRuleException("PAYOUT_IDEMPOTENCY_CONFLICT");
            return payout;
        }
        if (amount < settings.minimumPayoutMinor()) throw new FinanceRuleException("PAYOUT_BELOW_MINIMUM");
        if (amount > account.available()) throw new FinanceRuleException("PAYOUT_BALANCE_INSUFFICIENT");
        UUID id = UUID.randomUUID();
        String number = "PAY-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.ROOT);
        jdbc.update("""
                insert into shop_payout_requests
                  (id,payout_number,shop_id,idempotency_key,amount_minor,seller_note,requested_by,
                   bank_code,account_number,account_holder)
                values(?,?,?,?,?,?,?,?,?,?)
                """, id, number, shopId, idempotencyKey, amount, nullable(note), actor,
                bank.bankCode(), bank.accountNumber(), bank.accountHolder());
        updateAccount(account, account.available() - amount, account.pending() + amount, account.paidOut());
        insertEntry(shopId, "PAYOUT_RESERVED", -amount, account.available() - amount,
                "PAYOUT", id, "Funds reserved for payout request", actor, Instant.now());
        payoutEvent(id, null, "REQUESTED", actor, note, Instant.now());
        return payout(id).orElseThrow();
    }

    public Optional<PayoutState> lockPayout(UUID payoutId, UUID shopId) {
        String shop = shopId == null ? "" : " and shop_id=?";
        Object[] args = shopId == null ? new Object[]{payoutId} : new Object[]{payoutId, shopId};
        return jdbc.query("""
                select id,shop_id,amount_minor,status,version from shop_payout_requests
                where id=?""" + shop + " for update", (rs, row) -> new PayoutState(
                rs.getObject("id", UUID.class), rs.getObject("shop_id", UUID.class),
                rs.getLong("amount_minor"), rs.getString("status"), rs.getLong("version")), args)
                .stream().findFirst();
    }

    public void approvePayout(PayoutState state, UUID actor, String note, Instant at) {
        transitionPayout(state, "APPROVED", actor, note, at, null);
    }

    public void rejectPayout(PayoutState state, UUID actor, String note, Instant at) {
        releasePayout(state, actor, note, at, "REJECTED");
    }

    public void cancelPayout(PayoutState state, UUID actor, String note, Instant at) {
        releasePayout(state, actor, note, at, "CANCELLED");
    }

    public void markPayoutPaid(PayoutState state, UUID actor, String reference, String note, Instant at) {
        AccountState account = lockAccount(state.shopId());
        if (account.pending() < state.amount()) throw new IllegalStateException("Pending payout balance is inconsistent");
        if (jdbc.update("""
                update shop_payout_requests set status='PAID',paid_by=?,paid_at=?,payment_reference=?,
                    decision_note=coalesce(?,decision_note),version=version+1
                where id=? and status='APPROVED' and version=?
                """, actor, timestamp(at), reference.strip(), nullable(note), state.id(), state.version()) != 1) {
            throw new IllegalStateException("Payout state changed concurrently");
        }
        updateAccount(account, account.available(), account.pending() - state.amount(),
                Math.addExact(account.paidOut(), state.amount()));
        insertEntry(state.shopId(), "PAYOUT_PAID", 0, account.available(), "PAYOUT", state.id(),
                "Payout completed: " + reference.strip(), actor, at);
        payoutEvent(state.id(), state.status(), "PAID", actor, note, at);
    }

    public Optional<PayoutResponse> payout(UUID payoutId) {
        return jdbc.query(PAYOUT_SELECT + " where p.id=?", this::mapPayout, payoutId).stream().findFirst();
    }
    public Optional<PayoutResponse> payoutByKey(UUID shopId, String key) {
        return jdbc.query(PAYOUT_SELECT + " where p.shop_id=? and p.idempotency_key=?",
                this::mapPayout, shopId, key).stream().findFirst();
    }
    public List<PayoutResponse> payoutsForShop(UUID shopId, String status, int limit, int offset) {
        String filter = status == null ? "" : " and p.status=?";
        List<Object> args = new ArrayList<>(List.of(shopId));
        if (status != null) args.add(status);
        args.add(limit); args.add(offset);
        return jdbc.query(PAYOUT_SELECT + " where p.shop_id=?" + filter +
                " order by p.created_at desc,p.id desc limit ? offset ?", this::mapPayout, args.toArray());
    }
    public List<PayoutResponse> payoutsForAdmin(String status, int limit, int offset) {
        String filter = status == null ? "" : " where p.status=?";
        List<Object> args = new ArrayList<>();
        if (status != null) args.add(status);
        args.add(limit); args.add(offset);
        return jdbc.query(PAYOUT_SELECT + filter + " order by p.created_at,p.id limit ? offset ?",
                this::mapPayout, args.toArray());
    }

    public OrderMetrics orderMetrics(UUID shopId, Instant from, Instant to) {
        return jdbc.query("""
                select count(*) placed,
                  count(*) filter(where status in('COMPLETED','RETURNED')) completed,
                  count(*) filter(where status='CANCELLED') cancelled,
                  count(*) filter(where status='RETURNED') returned,
                  coalesce(avg(total_minor) filter(where status in('COMPLETED','RETURNED')),0)::bigint average_value
                from shop_orders where shop_id=? and created_at>=? and created_at<?
                """, (rs, row) -> new OrderMetrics(rs.getLong("placed"), rs.getLong("completed"),
                rs.getLong("cancelled"), rs.getLong("returned"), rs.getLong("average_value")),
                shopId, timestamp(from), timestamp(to)).getFirst();
    }

    public FinancialMetrics financialMetrics(UUID shopId, Instant from, Instant to) {
        return jdbc.query("""
                select coalesce(sum(amount_minor) filter(where entry_type='SALE_CREDIT'),0) gross,
                  -coalesce(sum(amount_minor) filter(where entry_type='PLATFORM_FEE'),0) fee,
                  -coalesce(sum(amount_minor) filter(where entry_type='SHIPPING_FEE'),0) shipping,
                  -coalesce(sum(amount_minor) filter(where entry_type='REFUND_DEBIT'),0) refunded,
                  coalesce(sum(amount_minor) filter(where entry_type='FEE_REVERSAL'),0) fee_reversed,
                  coalesce(sum(amount_minor) filter(where entry_type in
                    ('SALE_CREDIT','PLATFORM_FEE','SHIPPING_FEE','REFUND_DEBIT','FEE_REVERSAL')),0) net
                from shop_finance_entries where shop_id=? and occurred_at>=? and occurred_at<?
                """, (rs, row) -> new FinancialMetrics(rs.getLong("gross"), rs.getLong("fee"),
                rs.getLong("refunded"), rs.getLong("fee_reversed"), rs.getLong("net"), rs.getLong("shipping")),
                shopId, timestamp(from), timestamp(to)).getFirst();
    }

    public List<DailySalesResponse> dailySales(UUID shopId, Instant from, Instant to) {
        return jdbc.query("""
                select timezone('Asia/Ho_Chi_Minh',occurred_at)::date as sales_day,
                  count(*) filter(where entry_type='SALE_CREDIT') settled_orders,
                  coalesce(sum(amount_minor) filter(where entry_type='SALE_CREDIT'),0) gross,
                  -coalesce(sum(amount_minor) filter(where entry_type='PLATFORM_FEE'),0) fee,
                  -coalesce(sum(amount_minor) filter(where entry_type='SHIPPING_FEE'),0) shipping,
                  -coalesce(sum(amount_minor) filter(where entry_type='REFUND_DEBIT'),0) refunded,
                  coalesce(sum(amount_minor) filter(where entry_type in
                    ('SALE_CREDIT','PLATFORM_FEE','SHIPPING_FEE','REFUND_DEBIT','FEE_REVERSAL')),0) net
                from shop_finance_entries where shop_id=? and occurred_at>=? and occurred_at<?
                  and entry_type in('SALE_CREDIT','PLATFORM_FEE','SHIPPING_FEE','REFUND_DEBIT','FEE_REVERSAL')
                group by sales_day order by sales_day
                """, (rs, row) -> new DailySalesResponse(rs.getObject("sales_day", LocalDate.class),
                rs.getLong("settled_orders"), rs.getLong("gross"), rs.getLong("fee"),
                rs.getLong("refunded"), rs.getLong("net"), rs.getLong("shipping")), shopId, timestamp(from), timestamp(to));
    }

    public List<TopProductResponse> topProducts(UUID shopId, Instant from, Instant to, int limit) {
        return jdbc.query("""
                with sales as (
                  select oi.product_id,max(oi.product_name_snapshot) product_name,sum(oi.quantity) quantity_sold,
                         sum(oi.line_total_minor) gross
                  from shop_finance_settlements fs join order_items oi on oi.shop_order_id=fs.shop_order_id
                  where fs.shop_id=? and fs.settled_at>=? and fs.settled_at<? group by oi.product_id
                ), returned as (
                  select oi.product_id,max(oi.product_name_snapshot) product_name,
                         sum(ri.quantity) quantity_returned,sum(ri.requested_refund_minor) refunded
                  from refunds rf join return_requests rr on rr.id=rf.return_request_id
                  join return_items ri on ri.return_request_id=rr.id join order_items oi on oi.id=ri.order_item_id
                  where oi.shop_id=? and rf.status='SUCCEEDED' and rf.processed_at>=? and rf.processed_at<?
                  group by oi.product_id
                )
                select coalesce(s.product_id,r.product_id) product_id,
                       coalesce(s.product_name,r.product_name) product_name,
                       coalesce(s.quantity_sold,0) quantity_sold,
                       coalesce(r.quantity_returned,0) quantity_returned,
                       coalesce(s.gross,0) gross,coalesce(r.refunded,0) refunded,
                       coalesce(s.gross,0)-coalesce(r.refunded,0) net
                from sales s full join returned r on r.product_id=s.product_id
                order by net desc,quantity_sold desc,product_id limit ?
                """, (rs, row) -> new TopProductResponse(rs.getObject("product_id", UUID.class),
                rs.getString("product_name"), rs.getLong("quantity_sold"), rs.getLong("quantity_returned"),
                rs.getLong("gross"), rs.getLong("refunded"), rs.getLong("net")),
                shopId, timestamp(from), timestamp(to), shopId, timestamp(from), timestamp(to), limit);
    }

    public List<OrderStatusResponse> orderStatuses(UUID shopId, Instant from, Instant to) {
        return jdbc.query("""
                select status,count(*) count from shop_orders
                where shop_id=? and created_at>=? and created_at<? group by status order by status
                """, (rs, row) -> new OrderStatusResponse(rs.getString("status"), rs.getLong("count")),
                shopId, timestamp(from), timestamp(to));
    }

    public List<FinanceEntryResponse> entriesForExport(UUID shopId, Instant from, Instant to, int limit) {
        return jdbc.query("""
                select id,entry_type,amount_minor,balance_after_minor,currency,reference_type,
                       reference_id,description,occurred_at from shop_finance_entries
                where shop_id=? and occurred_at>=? and occurred_at<? order by occurred_at,id limit ?
                """, this::mapEntry, shopId, timestamp(from), timestamp(to), limit);
    }

    public UUID shopOwner(UUID shopId) {
        return jdbc.queryForObject("select owner_user_id from shops where id=?", UUID.class, shopId);
    }

    private void ensureSettlement(UUID shopId, UUID shopOrderId, UUID collectionId) {
        ensureShop(shopId);
        jdbc.update("""
                insert into shop_finance_settlements
                  (shop_id,shop_order_id,cod_collection_id,currency,gross_sales_minor,fee_base_minor,
                   platform_fee_rate_bp,platform_fee_minor,carrier_fee_minor)
                select so.shop_id,so.id,?,o.currency,so.total_minor,coalesce(sum(oi.line_total_minor),0),
                       fs.platform_fee_rate_bp,
                       coalesce(sum(oi.line_total_minor),0)*fs.platform_fee_rate_bp/10000,
                       case when so.shipping_plan is not null then coalesce(
                           (select sh.provider_fee_minor from shipments sh
                            where sh.shop_order_id=so.id and sh.request_state='CONFIRMED'),0) else 0 end
                from shop_orders so join orders o on o.id=so.order_id
                join shop_finance_settings fs on fs.shop_id=so.shop_id
                left join order_items oi on oi.shop_order_id=so.id
                where so.id=? and so.shop_id=? group by so.id,o.currency,fs.platform_fee_rate_bp
                on conflict(shop_order_id) do update set cod_collection_id=
                  coalesce(shop_finance_settlements.cod_collection_id,excluded.cod_collection_id)
                """, collectionId, shopOrderId, shopId);
    }

    private SettlementState lockSettlement(UUID shopOrderId) {
        return jdbc.query("""
                select id,shop_id,shop_order_id,gross_sales_minor,fee_base_minor,platform_fee_rate_bp,
                       platform_fee_minor,refunded_minor,fee_reversed_minor,status,carrier_fee_minor
                from shop_finance_settlements where shop_order_id=? for update
                """, (rs, row) -> new SettlementState(rs.getObject("id", UUID.class),
                rs.getObject("shop_id", UUID.class), rs.getObject("shop_order_id", UUID.class),
                rs.getLong("gross_sales_minor"), rs.getLong("fee_base_minor"),
                rs.getInt("platform_fee_rate_bp"), rs.getLong("platform_fee_minor"),
                rs.getLong("refunded_minor"), rs.getLong("fee_reversed_minor"), rs.getString("status"),
                rs.getLong("carrier_fee_minor")),
                shopOrderId).stream().findFirst().orElseThrow();
    }

    private AccountState lockAccount(UUID shopId) {
        ensureShop(shopId);
        return jdbc.query("""
                select shop_id,available_balance_minor,pending_payout_minor,paid_out_minor,version
                from shop_finance_accounts where shop_id=? for update
                """, (rs, row) -> new AccountState(rs.getObject("shop_id", UUID.class),
                rs.getLong("available_balance_minor"), rs.getLong("pending_payout_minor"),
                rs.getLong("paid_out_minor"), rs.getLong("version")), shopId).getFirst();
    }

    private AccountState post(AccountState account, String type, long amount, String referenceType,
                              UUID referenceId, String description, UUID actor, Instant at) {
        if (hasEntry(type, referenceId)) return account;
        long balance = Math.addExact(account.available(), amount);
        updateAccount(account, balance, account.pending(), account.paidOut());
        insertEntry(account.shopId(), type, amount, balance, referenceType, referenceId, description, actor, at);
        return new AccountState(account.shopId(), balance, account.pending(), account.paidOut(), account.version() + 1);
    }

    private void updateAccount(AccountState account, long available, long pending, long paidOut) {
        if (jdbc.update("""
                update shop_finance_accounts set available_balance_minor=?,pending_payout_minor=?,
                    paid_out_minor=?,version=version+1 where shop_id=? and version=?
                """, available, pending, paidOut, account.shopId(), account.version()) != 1) {
            throw new IllegalStateException("Finance account changed concurrently");
        }
    }

    private void insertEntry(UUID shopId, String type, long amount, long balance, String referenceType,
                             UUID referenceId, String description, UUID actor, Instant at) {
        jdbc.update("""
                insert into shop_finance_entries
                  (shop_id,entry_type,amount_minor,balance_after_minor,reference_type,reference_id,
                   description,actor_user_id,occurred_at)
                values (?,?,?,?,?,?,?,?,?)
                """, shopId, type, amount, balance, referenceType, referenceId,
                nullable(description), actor, timestamp(at));
    }

    private boolean hasEntry(String type, UUID referenceId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from shop_finance_entries where entry_type=? and reference_id=?)
                """, Boolean.class, type, referenceId));
    }

    private void releasePayout(PayoutState state, UUID actor, String note, Instant at, String target) {
        AccountState account = lockAccount(state.shopId());
        if (account.pending() < state.amount()) throw new IllegalStateException("Pending payout balance is inconsistent");
        if (jdbc.update("""
                update shop_payout_requests set status=?,reviewed_by=?,reviewed_at=?,decision_note=?,
                    version=version+1 where id=? and status=? and version=?
                """, target, actor, timestamp(at), nullable(note), state.id(), state.status(), state.version()) != 1) {
            throw new IllegalStateException("Payout state changed concurrently");
        }
        updateAccount(account, Math.addExact(account.available(), state.amount()),
                account.pending() - state.amount(), account.paidOut());
        insertEntry(state.shopId(), "PAYOUT_RELEASED", state.amount(), account.available() + state.amount(),
                "PAYOUT", state.id(), "Reserved payout funds released", actor, at);
        payoutEvent(state.id(), state.status(), target, actor, note, at);
    }

    private void transitionPayout(PayoutState state, String target, UUID actor, String note, Instant at,
                                  String reference) {
        if (jdbc.update("""
                update shop_payout_requests set status=?,reviewed_by=?,reviewed_at=?,decision_note=?,
                    payment_reference=coalesce(?,payment_reference),version=version+1
                where id=? and status=? and version=?
                """, target, actor, timestamp(at), nullable(note), reference, state.id(), state.status(),
                state.version()) != 1) throw new IllegalStateException("Payout state changed concurrently");
        payoutEvent(state.id(), state.status(), target, actor, note, at);
    }

    private void payoutEvent(UUID payoutId, String from, String to, UUID actor, String note, Instant at) {
        jdbc.update("""
                insert into shop_payout_events(payout_id,from_status,to_status,actor_user_id,note,occurred_at)
                values(?,?,?,?,?,?)
                """, payoutId, from, to, actor, nullable(note), timestamp(at));
    }

    private FinanceSettingsResponse mapSettings(ResultSet rs, int row) throws SQLException {
        return new FinanceSettingsResponse(rs.getObject("shop_id", UUID.class),
                rs.getInt("platform_fee_rate_bp"), rs.getLong("minimum_payout_minor"),
                rs.getLong("version"), instant(rs, "updated_at"));
    }
    private FinanceAccountResponse mapAccount(ResultSet rs, int row) throws SQLException {
        return new FinanceAccountResponse(rs.getObject("shop_id", UUID.class), rs.getString("currency"),
                rs.getLong("available_balance_minor"), rs.getLong("pending_payout_minor"),
                rs.getLong("paid_out_minor"), rs.getLong("version"), instant(rs, "updated_at"));
    }
    private FinanceEntryResponse mapEntry(ResultSet rs, int row) throws SQLException {
        return new FinanceEntryResponse(rs.getObject("id", UUID.class), rs.getString("entry_type"),
                rs.getLong("amount_minor"), rs.getLong("balance_after_minor"), rs.getString("currency"),
                rs.getString("reference_type"), rs.getObject("reference_id", UUID.class),
                rs.getString("description"), instant(rs, "occurred_at"));
    }
    private SettlementResponse mapSettlement(ResultSet rs, int row) throws SQLException {
        long gross = rs.getLong("gross_sales_minor"), fee = rs.getLong("platform_fee_minor");
        long refunded = rs.getLong("refunded_minor"), reversed = rs.getLong("fee_reversed_minor");
        return new SettlementResponse(rs.getObject("id", UUID.class), rs.getObject("shop_order_id", UUID.class),
                rs.getObject("cod_collection_id", UUID.class), rs.getString("currency"), gross,
                rs.getLong("fee_base_minor"), rs.getInt("platform_fee_rate_bp"), fee, refunded, reversed,
                gross - fee - refunded + reversed - rs.getLong("carrier_fee_minor"), rs.getString("status"),
                nullableInstant(rs, "settled_at"), rs.getLong("carrier_fee_minor"));
    }
    private PayoutResponse mapPayout(ResultSet rs, int row) throws SQLException {
        return new PayoutResponse(rs.getObject("id", UUID.class), rs.getString("payout_number"),
                rs.getObject("shop_id", UUID.class), rs.getLong("amount_minor"), rs.getString("currency"),
                rs.getString("status"), rs.getString("seller_note"), rs.getString("decision_note"),
                rs.getObject("requested_by", UUID.class), rs.getObject("reviewed_by", UUID.class),
                nullableInstant(rs, "reviewed_at"), rs.getObject("paid_by", UUID.class),
                nullableInstant(rs, "paid_at"), rs.getString("payment_reference"), rs.getLong("version"),
                instant(rs, "created_at"), instant(rs, "updated_at"), rs.getString("bank_code"),
                VietnamBanks.name(rs.getString("bank_code")), rs.getString("account_number"),
                rs.getString("account_holder"));
    }

    private static String refundStatus(long feeBase, long refunded) {
        if (refunded <= 0) return "SETTLED";
        return refunded >= feeBase ? "FULLY_REFUNDED" : "PARTIALLY_REFUNDED";
    }
    static long refundFeeReversal(long amount, long refundedAfter, long feeBase, int feeRateBp,
                                  long platformFee, long feeReversedBefore) {
        return refundedAfter == feeBase
                ? Math.subtractExact(platformFee, feeReversedBefore)
                : Math.multiplyExact(amount, feeRateBp) / 10_000L;
    }
    private static String nullable(String value) { return value == null || value.isBlank() ? null : value.strip(); }
    private static Timestamp timestamp(Instant value) { return Timestamp.from(value); }
    private static Instant instant(ResultSet rs, String name) throws SQLException { return rs.getTimestamp(name).toInstant(); }
    private static Instant nullableInstant(ResultSet rs, String name) throws SQLException {
        Timestamp value = rs.getTimestamp(name); return value == null ? null : value.toInstant();
    }

    private static final String PAYOUT_SELECT = """
            select p.id,p.payout_number,p.shop_id,p.amount_minor,p.currency,p.status,p.seller_note,
                   p.decision_note,p.requested_by,p.reviewed_by,p.reviewed_at,p.paid_by,p.paid_at,
                   p.payment_reference,p.version,p.created_at,p.updated_at,
                   p.bank_code,p.account_number,p.account_holder from shop_payout_requests p
            """;

    public record SettingsState(UUID shopId, int feeRateBp, long minimumPayoutMinor, long version) { }
    public record AccountState(UUID shopId, long available, long pending, long paidOut, long version) { }
    public record SettlementState(UUID id, UUID shopId, UUID shopOrderId, long grossSalesMinor,
                                  long feeBaseMinor, int feeRateBp, long platformFeeMinor,
                                  long refundedMinor, long feeReversedMinor, String status, long carrierFeeMinor) {
        public SettlementState(UUID id, UUID shopId, UUID shopOrderId, long grossSalesMinor,
                long feeBaseMinor, int feeRateBp, long platformFeeMinor, long refundedMinor,
                long feeReversedMinor, String status) {
            this(id, shopId, shopOrderId, grossSalesMinor, feeBaseMinor, feeRateBp,
                    platformFeeMinor, refundedMinor, feeReversedMinor, status, 0);
        }
    }
    public record PayoutState(UUID id, UUID shopId, long amount, String status, long version) { }
    public static final class FinanceRuleException extends RuntimeException {
        private final String code;
        public FinanceRuleException(String code) { super(code); this.code = code; }
        public String code() { return code; }
    }
}
