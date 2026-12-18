package com.fashioncommerce.fashioncommercebackend.commerce.payment.vietqr;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;

@Repository
public class VietQrRepository {
    private final JdbcTemplate jdbc;
    public VietQrRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    private static final String SELECT = """
            select p.id,p.order_id,o.buyer_id,p.amount_minor,p.status,p.expires_at,o.status order_status,
              q.provider_order_code,q.bank_code,q.bank_account,q.account_name,q.environment,q.transfer_content
            from payment_intents p join orders o on o.id=p.order_id
            join vietqr_payment_requests q on q.payment_intent_id=p.id
            """;
    public void register(UUID orderId, VietQrProperties config) {
        jdbc.update("""
                insert into vietqr_payment_requests(payment_intent_id,provider_order_code,bank_code,bank_account,
                  account_name,environment,transfer_content)
                select id,provider_payment_id,?,?,?,?,provider_payment_id from payment_intents
                where order_id=? and method='VIETQR'
                """, config.bankCode(), config.bankAccount(), config.accountName(), config.environment().name(), orderId);
    }
    public Optional<Request> find(UUID paymentId) { return jdbc.query(SELECT+" where p.id=?",this::map,paymentId).stream().findFirst(); }
    public Optional<Request> match(String code, String content, String account) {
        String resolved = code!=null&&!code.isBlank()?code:paymentCode(content);
        if(resolved==null) return Optional.empty();
        return jdbc.query(SELECT+" where q.provider_order_code=?",this::map,resolved).stream().findFirst();
    }
    public void lockOrder(UUID paymentId) {
        jdbc.queryForObject("select o.id from orders o join payment_intents p on p.order_id=o.id where p.id=? for update of o",UUID.class,paymentId);
    }
    public Event event(String externalId, UUID paymentId, String payload, String hash) {
        jdbc.update("""
                insert into payment_webhook_events(provider,provider_event_id,payment_intent_id,event_type,payload,signature_valid,payload_hash)
                values('SEPAY',?,?,'BANK_TRANSFER',?::jsonb,true,?) on conflict(provider,provider_event_id) do nothing
                """,externalId,paymentId,payload,hash);
        return jdbc.query("""
                select id,status,payload_hash from payment_webhook_events
                where provider='SEPAY' and provider_event_id=? for update
                """,(rs,n)->new Event(rs.getObject("id",UUID.class),rs.getString("status"),rs.getString("payload_hash")),externalId).getFirst();
    }
    public void processed(UUID eventId, String outcome) {
        jdbc.update("update payment_webhook_events set status=?,error_message=?,processed_at=now() where id=?",
                "PAID".equals(outcome)?"PROCESSED":"IGNORED","PAID".equals(outcome)?null:outcome,eventId);
    }
    public void review(Event event, Request request, String reason, long amount, String bank, String reference) {
        jdbc.update("""
                insert into vietqr_payment_cases(event_id,payment_intent_id,case_key,reason,amount_minor,bank_account,transfer_reference)
                values(?,?,?,?,?,?,?) on conflict(case_key) do nothing
                """,event.id(),request==null?null:request.id(),"EVENT:"+event.id(),reason,amount,bank,reference);
        processed(event.id(),reason);
    }
    public List<UUID> duePayments(int limit) {
        return jdbc.queryForList("select id from payment_intents where method='VIETQR' and status='PENDING' and expires_at<=now() order by expires_at limit ?",UUID.class,limit);
    }
    public void markExpired(UUID paymentId) { jdbc.update("update payment_intents set status='EXPIRED' where id=? and status in('PENDING','CANCELLED')",paymentId); }
    public void markPaid(Request request) {
        if(jdbc.update("update payment_intents set status='PAID',paid_at=now() where id=? and status='PENDING'",request.id())!=1) throw new IllegalStateException("Payment changed concurrently");
        if(jdbc.update("update orders set status='CONFIRMED',paid_at=now() where id=? and status='PENDING_PAYMENT'",request.orderId())!=1) throw new IllegalStateException("Order changed concurrently");
        jdbc.update("""
                insert into order_status_history(order_id,from_status,to_status,note)
                values(?,'PENDING_PAYMENT','CONFIRMED','VietQR payment verified')
                """,request.orderId());
        jdbc.update("""
                insert into order_status_history(shop_order_id,from_status,to_status,note)
                select id,'PENDING_PAYMENT','PENDING_CONFIRMATION','VietQR payment verified'
                from shop_orders where order_id=? and status='PENDING_PAYMENT'
                """,request.orderId());
        jdbc.update("update shop_orders set status='PENDING_CONFIRMATION' where order_id=? and status='PENDING_PAYMENT'",request.orderId());
    }
    public Optional<String> issue(UUID paymentId) {
        return jdbc.queryForList("select reason from vietqr_payment_cases where payment_intent_id=? and status='OPEN' order by created_at desc limit 1",String.class,paymentId).stream().findFirst();
    }
    public boolean cancellationRefunded(UUID paymentId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from vietqr_payment_cases where payment_intent_id=? and reason='CANCELLED_PAID_ORDER')
                  and not exists(select 1 from vietqr_payment_cases c where c.payment_intent_id=? and c.reason='CANCELLED_PAID_ORDER'
                    and (c.status<>'RESOLVED' or not exists(select 1 from refunds r where r.payment_intent_id=c.payment_intent_id
                      and r.shop_order_id=c.shop_order_id and r.status='SUCCEEDED' and r.amount_minor=c.amount_minor)))
                """,Boolean.class,paymentId,paymentId));
    }
    public List<Owner> shopOwners(UUID orderId) {
        return jdbc.query("select s.owner_user_id,so.shop_id,so.id from shop_orders so join shops s on s.id=so.shop_id where so.order_id=?",
                (rs,n)->new Owner(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getObject(3,UUID.class)),orderId);
    }
    public List<PaymentCase> cases(String status, int limit, int offset) {
        return jdbc.query("""
                select c.id,c.reason,c.amount_minor,c.bank_account,c.transfer_reference,c.status,c.resolution_note,
                  c.created_at,o.order_number,c.payment_intent_id,c.shop_order_id,c.return_request_id,q.environment
                from vietqr_payment_cases c left join payment_intents p on p.id=c.payment_intent_id
                left join orders o on o.id=p.order_id left join vietqr_payment_requests q on q.payment_intent_id=p.id
                where c.status=? order by c.created_at desc,c.id limit ? offset ?
                """,(rs,n)->new PaymentCase(rs.getObject(1,UUID.class),rs.getString(2),rs.getLong(3),rs.getString(4),rs.getString(5),
                rs.getString(6),rs.getString(7),rs.getTimestamp(8).toInstant(),rs.getString(9),rs.getObject(10,UUID.class),rs.getObject(11,UUID.class),rs.getObject(12,UUID.class),rs.getString(13)),status,limit,offset);
    }
    public Optional<RefundCase> refundCase(UUID id,boolean lock) {
        return jdbc.query("""
                select c.id,c.status,c.reason,c.amount_minor,c.payment_intent_id,c.shop_order_id,c.return_request_id,
                  so.shop_id,o.buyer_id,q.environment from vietqr_payment_cases c
                left join payment_intents p on p.id=c.payment_intent_id left join orders o on o.id=p.order_id
                left join vietqr_payment_requests q on q.payment_intent_id=p.id
                left join shop_orders so on so.id=c.shop_order_id where c.id=?
                """+(lock?" for update of c":""),(rs,n)->new RefundCase(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),
                rs.getLong(4),rs.getObject(5,UUID.class),rs.getObject(6,UUID.class),rs.getObject(7,UUID.class),rs.getObject(8,UUID.class),rs.getObject(9,UUID.class),rs.getString(10)),id).stream().findFirst();
    }
    public void cancellationRefund(RefundCase value,String reference,UUID actor,
            com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankSnapshot bank) {
        if(jdbc.update("""
                insert into refunds(order_id,shop_order_id,payment_intent_id,refund_number,amount_minor,method,
                  provider_refund_id,status,reason,processed_by,processed_at,bank_code,account_number,account_holder)
                select p.order_id,?,p.id,?,?,'BANK_TRANSFER',?,'SUCCEEDED','Cancelled prepaid shop order',?,now(),?,?,?
                from payment_intents p where p.id=? and p.status='PAID'
                  and exists(select 1 from shop_orders so where so.id=? and so.status='CANCELLED')
                """,value.shopOrderId(),"REF-"+UUID.randomUUID().toString().replace("-",""),value.amount(),reference,actor,
                bank.bankCode(),bank.accountNumber(),bank.accountHolder(),value.paymentId(),value.shopOrderId())!=1)
            throw new IllegalStateException("Cancelled prepaid order is not refundable");
    }
    public boolean resolve(UUID caseId, UUID actor, String note) {
        return jdbc.update("update vietqr_payment_cases set status='RESOLVED',resolved_by=?,resolved_at=now(),resolution_note=? where id=? and status='OPEN'",actor,note,caseId)==1;
    }
    public static String canonicalContent(String content) { return content==null?"":content.replaceAll("\\s+","").toUpperCase(Locale.ROOT); }
    public static String paymentCode(String content) {
        var matcher=java.util.regex.Pattern.compile("FC[0-9A-F]{20}").matcher(canonicalContent(content));
        Set<String> matches=new HashSet<>();
        while(matcher.find()) matches.add(matcher.group());
        return matches.size()==1?matches.iterator().next():null;
    }
    private Request map(ResultSet rs,int row) throws SQLException {
        return new Request(rs.getObject("id",UUID.class),rs.getObject("order_id",UUID.class),rs.getObject("buyer_id",UUID.class),
                rs.getLong("amount_minor"),rs.getString("status"),rs.getTimestamp("expires_at").toInstant(),rs.getString("order_status"),
                rs.getString("provider_order_code"),rs.getString("bank_code"),rs.getString("bank_account"),rs.getString("account_name"),
                rs.getString("environment"),rs.getString("transfer_content"));
    }
    public record Request(UUID id,UUID orderId,UUID buyerId,long amount,String status,Instant expiresAt,String orderStatus,
                          String code,String bankCode,String bankAccount,String accountName,String environment,String content) { }
    public record Event(UUID id,String status,String hash) { }
    public record Owner(UUID userId,UUID shopId,UUID shopOrderId) { }
    public record PaymentCase(UUID id,String reason,long amountMinor,String bankAccount,String reference,String status,
                              String resolutionNote,Instant createdAt,String orderNumber,UUID paymentId,UUID shopOrderId,UUID returnRequestId,String environment) { }
    public record RefundCase(UUID id,String status,String reason,long amount,UUID paymentId,UUID shopOrderId,
                             UUID returnId,UUID shopId,UUID buyerId,String environment) {
        public boolean requiresRefund() { return Set.of("RETURN_REFUND_REQUIRED","CANCELLED_PAID_ORDER").contains(reason); }
    }
}
