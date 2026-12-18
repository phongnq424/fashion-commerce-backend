package com.fashioncommerce.fashioncommercebackend.commerce.returns;

import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.*;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankSnapshot;
import com.fashioncommerce.fashioncommercebackend.finance.bank.VietnamBanks;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import java.sql.*;
import java.time.Instant;
import java.util.*;

@Repository
public class ReturnRepository {
    private final JdbcTemplate jdbc; private final ObjectMapper mapper;
    public ReturnRepository(JdbcTemplate jdbc,ObjectMapper mapper){this.jdbc=jdbc;this.mapper=mapper;}

    public Optional<ReturnableOrder> returnableOrder(UUID buyerId,UUID shopOrderId){
        return jdbc.query("""
            select so.id shop_order_id,so.order_id,so.shop_id,so.shop_order_number,so.status,
                   -- Deadline fixed at carrier-verified delivery; buyer confirmation closes the window early.
                   case when so.buyer_received_confirmed_at is not null then null
                        else so.claim_deadline_at end claim_deadline_at,
                   o.buyer_id,o.payment_method,
                   pi.id payment_id,pi.status payment_status,
                   (select c.status from cod_collections c where c.shop_order_id=so.id) cod_status
            from shop_orders so join orders o on o.id=so.order_id
            left join lateral (select value.id,value.status from payment_intents value
                where value.order_id=o.id order by value.created_at desc limit 1) pi on true
            where so.id=? and o.buyer_id=? for update of so
            """,(rs,n)->new ReturnableOrder(rs.getObject("shop_order_id",UUID.class),rs.getObject("order_id",UUID.class),
            rs.getObject("shop_id",UUID.class),rs.getString("shop_order_number"),rs.getString("status"),
            nullableInstant(rs,"claim_deadline_at"),rs.getObject("buyer_id",UUID.class),rs.getString("payment_method"),
            rs.getObject("payment_id",UUID.class),rs.getString("payment_status"),
            rs.getString("cod_status")),shopOrderId,buyerId).stream().findFirst();
    }

    public List<ReturnableItem> returnableItems(UUID shopOrderId,Collection<UUID> itemIds){
        if(itemIds.isEmpty()) return List.of();
        String marks=String.join(",",Collections.nCopies(itemIds.size(),"?"));
        List<Object> args=new ArrayList<>();args.add(shopOrderId);args.addAll(itemIds);
        return jdbc.query("""
            select oi.id,oi.product_id,oi.variant_id,oi.product_name_snapshot,oi.seller_sku_snapshot,
                   oi.quantity,oi.line_total_minor,
                   coalesce((select sum(ri.quantity) from return_items ri join return_requests rr on rr.id=ri.return_request_id
                     where ri.order_item_id=oi.id and rr.status not in ('REJECTED','CANCELLED')),0) returned_quantity,
                   coalesce((select sum(ri.requested_refund_minor) from return_items ri join return_requests rr on rr.id=ri.return_request_id
                     where ri.order_item_id=oi.id and rr.status not in ('REJECTED','CANCELLED')),0) returned_refund
            from order_items oi where oi.shop_order_id=? and oi.id in ("""+marks+") order by oi.id for update of oi",
            (rs,n)->new ReturnableItem(rs.getObject("id",UUID.class),rs.getObject("product_id",UUID.class),
            rs.getObject("variant_id",UUID.class),rs.getString("product_name_snapshot"),rs.getString("seller_sku_snapshot"),
            rs.getInt("quantity"),rs.getLong("line_total_minor"),rs.getInt("returned_quantity"),
            rs.getLong("returned_refund")),args.toArray());
    }

    public UUID create(ReturnableOrder order,CreateReturnRequest request,List<NewReturnItem> items){
        UUID id=UUID.randomUUID();
        jdbc.update("""
            insert into return_requests(id,shop_order_id,order_id,buyer_id,reason_code,description,evidence_keys)
            values(?,?,?,?,?,?,?::jsonb)""",id,order.shopOrderId(),order.orderId(),order.buyerId(),
            request.reasonCode().strip(),nullable(request.description()),json(request.evidenceKeys()==null?List.of():request.evidenceKeys()));
        jdbc.batchUpdate("""
            insert into return_items(return_request_id,shop_order_id,order_item_id,quantity,requested_refund_minor)
            values(?,?,?,?,?)""",items.stream().map(i->new Object[]{id,order.shopOrderId(),i.orderItemId(),i.quantity(),i.refundMinor()}).toList());
        event(id,null,"REQUESTED",order.buyerId(),"Return requested",Instant.now());return id;
    }

    public List<ReturnSummaryResponse> buyerSummaries(UUID buyerId,int limit,int offset){return summaries("rr.buyer_id=?",buyerId,limit,offset);}
    public List<ReturnSummaryResponse> shopSummaries(UUID shopId,int limit,int offset){return summaries("so.shop_id=?",shopId,limit,offset);}
    public UUID shopOwner(UUID shopId){return jdbc.queryForObject("select owner_user_id from shops where id=?",UUID.class,shopId);}
    private List<ReturnSummaryResponse> summaries(String where,UUID id,int limit,int offset){return jdbc.query("""
        select rr.id,rr.order_id,rr.shop_order_id,so.shop_order_number,rr.status,rr.reason_code,
               coalesce((select sum(requested_refund_minor) from return_items where return_request_id=rr.id),0) refund,
               rr.created_at,rr.updated_at from return_requests rr join shop_orders so on so.id=rr.shop_order_id
        where """+" "+where+" order by rr.created_at desc,rr.id desc limit ? offset ?",(rs,n)->new ReturnSummaryResponse(
        rs.getObject("id",UUID.class),rs.getObject("order_id",UUID.class),rs.getObject("shop_order_id",UUID.class),
        rs.getString("shop_order_number"),rs.getString("status"),rs.getString("reason_code"),rs.getLong("refund"),
        instant(rs,"created_at"),instant(rs,"updated_at")),id,limit,offset);}

    public Optional<ReturnState> forBuyerUpdate(UUID buyerId,UUID returnId){return state("rr.buyer_id=?",buyerId,returnId);}
    public Optional<ReturnState> forShopUpdate(UUID shopId,UUID returnId){return state("so.shop_id=?",shopId,returnId);}
    private Optional<ReturnState> state(String owner,Object ownerId,UUID id){return jdbc.query("""
        select rr.id,rr.order_id,rr.shop_order_id,so.shop_id,rr.buyer_id,rr.status,rr.version,o.payment_method,
               pi.id payment_id,pi.status payment_status,(select status from cod_collections where shop_order_id=so.id) cod_status
        from return_requests rr join shop_orders so on so.id=rr.shop_order_id join orders o on o.id=rr.order_id
        left join lateral(select value.id,value.status from payment_intents value where value.order_id=o.id order by value.created_at desc limit 1)pi on true
        where rr.id=? and """+" "+owner+" for update of rr,so",(rs,n)->new ReturnState(rs.getObject("id",UUID.class),
        rs.getObject("order_id",UUID.class),rs.getObject("shop_order_id",UUID.class),rs.getObject("shop_id",UUID.class),
        rs.getObject("buyer_id",UUID.class),rs.getString("status"),rs.getLong("version"),rs.getString("payment_method"),
        rs.getObject("payment_id",UUID.class),rs.getString("payment_status"),rs.getString("cod_status")),id,ownerId).stream().findFirst();}

    public void transition(ReturnState s,String to,UUID actor,String note,Instant at){
        String fields=switch(to){case "APPROVED","REJECTED"->",decided_by=?,decided_at=?,decision_note=?";
            case "RETURNING"->",dispatched_at=?";case "RECEIVED"->",received_at=?,received_by=?";
            case "CANCELLED"->",cancelled_at=?";default->"";};
        List<Object>a=new ArrayList<>(List.of(to));
        if(Set.of("APPROVED","REJECTED").contains(to)){a.add(actor);a.add(ts(at));a.add(nullable(note));}
        else if("RETURNING".equals(to)){a.add(ts(at));} else if("RECEIVED".equals(to)){a.add(ts(at));a.add(actor);}
        else if("CANCELLED".equals(to)){a.add(ts(at));} a.add(s.id());a.add(s.version());
        if(jdbc.update("update return_requests set status=?,version=version+1"+fields+" where id=? and version=?",a.toArray())!=1)
            throw new IllegalStateException("Return state changed concurrently");
        event(s.id(),s.status(),to,actor,note,at);
    }

    public void dispatch(ReturnState s,DispatchReturnRequest r,UUID actor,Instant at){
        jdbc.update("insert into return_shipments(return_request_id,carrier_code,tracking_number,shipped_at) values(?,?,?,?)",
            s.id(),r.carrierCode().strip().toUpperCase(Locale.ROOT),r.trackingNumber().strip(),ts(at));
        transition(s,"RETURNING",actor,"Return handed to carrier",at);
    }

    public void restock(ReturnState s,UUID actor){
        List<StockRow> rows=jdbc.query("""
            select ri.order_item_id,oi.variant_id,oi.shop_id,ri.quantity,b.quantity_on_hand
            from return_items ri join order_items oi on oi.id=ri.order_item_id
            join inventory_balances b on b.variant_id=oi.variant_id where ri.return_request_id=?
            order by oi.variant_id for update of b""",(rs,n)->new StockRow(rs.getObject("order_item_id",UUID.class),
            rs.getObject("variant_id",UUID.class),rs.getObject("shop_id",UUID.class),rs.getInt("quantity"),rs.getInt("quantity_on_hand")),s.id());
        Integer expectedRows=jdbc.queryForObject("select count(*) from return_items where return_request_id=?",Integer.class,s.id());
        if(expectedRows==null||rows.size()!=expectedRows) throw new IllegalStateException("Missing inventory balance for returned item");
        for(StockRow row:rows){
            if(jdbc.update("update inventory_balances set quantity_on_hand=quantity_on_hand+?,version=version+1 where variant_id=?",
                row.quantity(),row.variantId())!=1) throw new IllegalStateException("Inventory balance changed while restocking return");
            jdbc.update("""
            insert into inventory_movements(id,variant_id,shop_id,quantity_delta,quantity_after,reason,reference_type,reference_id,performed_by,note)
            values(?,?,?,?,?,'RETURN_IN','RETURN_REQUEST',?,?, 'Restocked from approved return')""",UUID.randomUUID(),row.variantId(),row.shopId(),
            row.quantity(),row.onHand()+row.quantity(),s.id(),actor);
        }
        Boolean full=jdbc.queryForObject("""
            select not exists(select 1 from order_items oi where oi.shop_order_id=? and
            oi.quantity>coalesce((select sum(ri.quantity) from return_items ri join return_requests rr on rr.id=ri.return_request_id
            where ri.order_item_id=oi.id and rr.status in('RECEIVED','REFUNDED')),0))""",Boolean.class,s.shopOrderId());
        if(Boolean.TRUE.equals(full)) jdbc.update("update shop_orders set status='RETURNED' where id=?",s.shopOrderId());
    }

    public RefundResponse refund(ReturnState s,long amount,String reference,UUID actor,Instant at,String note){
        UUID id=UUID.randomUUID();String number="REF-"+UUID.randomUUID().toString().replace("-","").substring(0,20).toUpperCase(Locale.ROOT);
        String method="VIETQR".equals(s.paymentMethod())?"BANK_TRANSFER":"MANUAL_COD";
        jdbc.update("""
            insert into refunds(id,order_id,shop_order_id,return_request_id,payment_intent_id,refund_number,
            amount_minor,method,provider_refund_id,status,reason,processed_by,processed_at)
            values(?,?,?,?,?,?,?,?,?,'SUCCEEDED',?,?,?)""",id,s.orderId(),s.shopOrderId(),s.id(),s.paymentId(),
            number,amount,method,reference.strip(),nullable(note)==null?"Manual bank refund":nullable(note),actor,ts(at));
        jdbc.update("insert into refund_events(id,refund_id,from_status,to_status,actor_user_id,reference,note,occurred_at) values(?,?,null,'SUCCEEDED',?,?,?,?)",
            UUID.randomUUID(),id,actor,reference.strip(),nullable(note),ts(at));
        if(jdbc.update("update return_requests set status='REFUNDED',version=version+1 where id=? and status='RECEIVED'",s.id())!=1)
            throw new IllegalStateException("Return state changed while refunding");
        event(s.id(),s.status(),"REFUNDED",actor,note,at);
        return new RefundResponse(id,number,amount,method,"SUCCEEDED",reference.strip(),actor,at);
    }

    public void queueVietQrRefund(ReturnState state,long amount) {
        if(!"VIETQR".equals(state.paymentMethod()) || !"PAID".equals(state.paymentStatus())) return;
        jdbc.update("""
                insert into vietqr_payment_cases(payment_intent_id,shop_order_id,return_request_id,case_key,reason,amount_minor)
                values(?,?,?,?,'RETURN_REFUND_REQUIRED',?) on conflict(case_key) do nothing
                """,state.paymentId(),state.shopOrderId(),state.id(),"RETURN:"+state.id(),amount);
    }

    public Optional<ReturnResponse> detailForBuyer(UUID buyerId,UUID id){return detail("rr.buyer_id=?",buyerId,id);}
    public Optional<ReturnResponse> detailForShop(UUID shopId,UUID id){return detail("so.shop_id=?",shopId,id);}
    private Optional<ReturnResponse> detail(String owner,UUID ownerId,UUID id){
        var base=jdbc.query("""
            select rr.*,so.shop_id,so.shop_order_number,sh.carrier_code,sh.tracking_number,o.payment_method,
                (select c.status from cod_collections c where c.shop_order_id=so.id) cod_status,u.display_name buyer_name
            from return_requests rr join orders o on o.id=rr.order_id join users u on u.id=rr.buyer_id
            join shop_orders so on so.id=rr.shop_order_id left join return_shipments sh on sh.return_request_id=rr.id
            where rr.id=? and """+" "+owner,(rs,n)->new DetailRow(rs.getObject("id",UUID.class),rs.getObject("order_id",UUID.class),
            rs.getObject("shop_order_id",UUID.class),rs.getString("shop_order_number"),rs.getObject("shop_id",UUID.class),
            rs.getObject("buyer_id",UUID.class),rs.getString("reason_code"),rs.getString("description"),strings(rs.getString("evidence_keys")),
            rs.getString("status"),rs.getString("decision_note"),instant(rs,"created_at"),nullableInstant(rs,"dispatched_at"),
            nullableInstant(rs,"received_at"),rs.getString("carrier_code"),rs.getString("tracking_number"),rs.getString("payment_method"),rs.getString("cod_status"),rs.getString("buyer_name")),id,ownerId).stream().findFirst();
        return base.map(b->{List<ReturnItemResponse> items=items(id);long total=items.stream().mapToLong(ReturnItemResponse::requestedRefundMinor).sum();
            return b.response(items,total,refund(id).orElse(null),events(id));});}
    private List<ReturnItemResponse> items(UUID id){return jdbc.query("""
        select ri.order_item_id,oi.product_id,oi.variant_id,oi.product_name_snapshot,
        oi.seller_sku_snapshot,oi.quantity purchased,ri.quantity returned,ri.requested_refund_minor from return_items ri
        join order_items oi on oi.id=ri.order_item_id where ri.return_request_id=? order by oi.created_at,oi.id""",(rs,n)->new ReturnItemResponse(
        rs.getObject("order_item_id",UUID.class),rs.getObject("product_id",UUID.class),rs.getObject("variant_id",UUID.class),rs.getString("product_name_snapshot"),
        rs.getString("seller_sku_snapshot"),rs.getInt("purchased"),rs.getInt("returned"),rs.getLong("requested_refund_minor")),id);}
    private Optional<RefundResponse> refund(UUID id){return jdbc.query("select id,refund_number,amount_minor,method,status,provider_refund_id,processed_by,processed_at,bank_code,account_number,account_holder from refunds where return_request_id=?",
        (rs,n)->new RefundResponse(rs.getObject("id",UUID.class),rs.getString("refund_number"),rs.getLong("amount_minor"),rs.getString("method"),rs.getString("status"),
        rs.getString("provider_refund_id"),rs.getObject("processed_by",UUID.class),nullableInstant(rs,"processed_at"),
        rs.getString("bank_code"),VietnamBanks.name(rs.getString("bank_code")),rs.getString("account_number"),rs.getString("account_holder")),id).stream().findFirst();}

    /** Ghi tài khoản người mua đã nhận tiền vào phiếu hoàn tiền (ảnh chụp, không đổi theo tài khoản về sau). */
    public void attachRefundAccount(UUID refundId,BankSnapshot bank){
        jdbc.update("update refunds set bank_code=?,account_number=?,account_holder=? where id=?",
            bank.bankCode(),bank.accountNumber(),bank.accountHolder(),refundId);
    }
    private List<ReturnEventResponse> events(UUID id){return jdbc.query("select id,from_status,to_status,actor_user_id,note,occurred_at from return_request_events where return_request_id=? order by occurred_at,created_at,id",
        (rs,n)->new ReturnEventResponse(rs.getObject("id",UUID.class),rs.getString("from_status"),rs.getString("to_status"),rs.getObject("actor_user_id",UUID.class),rs.getString("note"),instant(rs,"occurred_at")),id);}
    private void event(UUID id,String from,String to,UUID actor,String note,Instant at){jdbc.update("insert into return_request_events(id,return_request_id,from_status,to_status,actor_user_id,note,occurred_at) values(?,?,?,?,?,?,?)",
        UUID.randomUUID(),id,from,to,actor,nullable(note),ts(at));}
    private String json(Object v){try{return mapper.writeValueAsString(v);}catch(JacksonException e){throw new IllegalArgumentException(e);}}
    private List<String> strings(String v){try{return mapper.readValue(v,new TypeReference<>(){});}catch(JacksonException e){throw new IllegalStateException(e);}}
    private static String nullable(String v){return v==null||v.isBlank()?null:v.strip();} private static Timestamp ts(Instant v){return Timestamp.from(v);}
    private static Instant instant(ResultSet r,String c)throws SQLException{return r.getTimestamp(c).toInstant();} private static Instant nullableInstant(ResultSet r,String c)throws SQLException{Timestamp t=r.getTimestamp(c);return t==null?null:t.toInstant();}
    /** claimDeadlineAt: stored deadline of the claim window, or null when it is closed (buyer confirmed receipt). */
    public record ReturnableOrder(UUID shopOrderId,UUID orderId,UUID shopId,String number,String status,Instant claimDeadlineAt,UUID buyerId,String paymentMethod,UUID paymentId,String paymentStatus,String codStatus){}
    public record ReturnableItem(UUID id,UUID productId,UUID variantId,String name,String sku,int purchased,long lineTotal,int returned,long returnedRefund){}
    public record NewReturnItem(UUID orderItemId,int quantity,long refundMinor){}
    public record ReturnState(UUID id,UUID orderId,UUID shopOrderId,UUID shopId,UUID buyerId,String status,long version,String paymentMethod,UUID paymentId,String paymentStatus,String codStatus){}
    private record StockRow(UUID itemId,UUID variantId,UUID shopId,int quantity,int onHand){}
    private record DetailRow(UUID id,UUID orderId,UUID shopOrderId,String number,UUID shopId,UUID buyerId,String reason,String description,List<String> evidence,String status,String decision,Instant created,Instant dispatched,Instant received,String carrier,String tracking,String paymentMethod,String codStatus,String buyerName){ReturnResponse response(List<ReturnItemResponse> items,long total,RefundResponse refund,List<ReturnEventResponse> events){return new ReturnResponse(id,orderId,shopOrderId,number,shopId,buyerId,reason,description,evidence,status,decision,created,dispatched,received,carrier,tracking,items,total,refund,events,paymentMethod,codStatus,buyerName);}}
}
