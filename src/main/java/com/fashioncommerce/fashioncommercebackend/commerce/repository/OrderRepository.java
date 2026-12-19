package com.fashioncommerce.fashioncommercebackend.commerce.repository;

import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.*;
import com.fashioncommerce.fashioncommercebackend.commerce.completion.ReceiptConfirmationPolicy;
import com.fashioncommerce.fashioncommercebackend.commerce.payment.PaymentMethodStrategy.InventoryMode;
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
public class OrderRepository {
    /**
     * The buyer may cancel only before any shop has accepted its part of the order. This one rule backs
     * both the cancel check and the cancellable flag the buyer's screens show, so they cannot drift apart.
     */
    private static final String BUYER_CANCELLABLE_SQL = """
            (o.status in ('PENDING_PAYMENT','CONFIRMED') and not exists (
                select 1 from shop_orders so where so.order_id=o.id
                and so.status not in ('PENDING_PAYMENT','PENDING_CONFIRMATION','CANCELLED')))
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final com.fashioncommerce.fashioncommercebackend.common.asset.AssetUrlResolver assetUrls;
    private final ShopOrderRepository shipments;

    public OrderRepository(JdbcTemplate jdbc, ObjectMapper mapper,
                           com.fashioncommerce.fashioncommercebackend.common.asset.AssetUrlResolver assetUrls,
                           ShopOrderRepository shipments) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.assetUrls = assetUrls;
        this.shipments = shipments;
    }

    public IdempotencyRow claimIdempotency(UUID buyerId, String key, String requestHash) {
        jdbc.update("""
                insert into order_idempotency_keys (buyer_id,idempotency_key,request_hash)
                values (?,?,?) on conflict (buyer_id,idempotency_key) do nothing
                """, buyerId, key, requestHash);
        return jdbc.query("""
                select buyer_id,idempotency_key,request_hash,order_id,created_at,expires_at
                from order_idempotency_keys where buyer_id=? and idempotency_key=? for update
                """, this::mapIdempotency, buyerId, key).stream().findFirst().orElseThrow();
    }

    public void completeIdempotency(UUID buyerId, String key, UUID orderId) {
        if (jdbc.update("""
                update order_idempotency_keys set order_id=?
                where buyer_id=? and idempotency_key=? and order_id is null
                """, orderId, buyerId, key) != 1) {
            throw new IllegalStateException("Order idempotency claim was lost");
        }
    }

    public List<VariantOrderRow> lockVariants(Collection<UUID> variantIds) {
        if (variantIds.isEmpty()) return List.of();
        String placeholders = String.join(",", Collections.nCopies(variantIds.size(), "?"));
        return jdbc.query("""
                select v.id variant_id,v.product_id,v.shop_id,v.price_minor,
                       v.status variant_status,p.status product_status,s.status shop_status,
                       b.quantity_on_hand,b.quantity_reserved
                from product_variants v
                join products p on p.id=v.product_id
                join shops s on s.id=v.shop_id
                join inventory_balances b on b.variant_id=v.id and b.shop_id=v.shop_id
                where v.id in (""" + placeholders + ") order by v.id for update of b",
                this::mapVariant, variantIds.toArray());
    }

    public record CheckoutShopSettings(boolean allowCod, boolean autoAcceptOrders) { }

    public Map<UUID, CheckoutShopSettings> checkoutSettings(Collection<UUID> shopIds) {
        if (shopIds.isEmpty()) return Map.of();
        String placeholders = String.join(",", Collections.nCopies(shopIds.size(), "?"));
        Map<UUID, CheckoutShopSettings> result = new HashMap<>();
        jdbc.query("select shop_id,allow_cod,auto_accept_orders from shop_settings where shop_id in ("
                + placeholders + ")", (org.springframework.jdbc.core.RowCallbackHandler) rs ->
                result.put(rs.getObject("shop_id", UUID.class), new CheckoutShopSettings(
                        rs.getBoolean("allow_cod"), rs.getBoolean("auto_accept_orders"))), shopIds.toArray());
        return result;
    }

    public void insertOrder(NewOrder order) {
        jdbc.update("""
                insert into orders
                    (id,order_number,buyer_id,currency,recipient_snapshot,payment_method,status,
                     items_subtotal_minor,shipping_fee_minor,discount_total_minor,grand_total_minor,buyer_note)
                values (?,?,?,?,?::jsonb,?,?,?,?,?,?,?)
                """, order.id(), order.orderNumber(), order.buyerId(), order.currency(), json(order.recipient()),
                order.paymentMethod().name(), order.status(), order.itemsSubtotalMinor(), order.shippingFeeMinor(),
                order.discountTotalMinor(), order.grandTotalMinor(), nullable(order.buyerNote()));
        insertOrderHistory(order.id(), null, null, order.status(), order.buyerId(), "Order placed");
    }

    public void insertShopOrders(List<NewShopOrder> shops) {
        jdbc.batchUpdate("""
                insert into shop_orders
                    (id,order_id,shop_id,shop_order_number,status,items_subtotal_minor,
                     shipping_fee_minor,discount_total_minor,total_minor,shipping_plan)
                values (?,?,?,?,?,?,?,?,?,?::jsonb)
                """, shops.stream().map(shop -> new Object[]{shop.id(), shop.orderId(), shop.shopId(),
                shop.shopOrderNumber(), shop.status(), shop.itemsSubtotalMinor(), shop.shippingFeeMinor(),
                shop.discountTotalMinor(), shop.totalMinor(), shop.shippingPlan() == null ? null : json(shop.shippingPlan())}).toList());
        jdbc.batchUpdate("update shop_orders set confirmed_at=now() where id=? and status='PROCESSING'",
                shops.stream().map(shop -> new Object[]{shop.id()}).toList());
        jdbc.batchUpdate("""
                insert into order_status_history (shop_order_id,from_status,to_status,actor_user_id,note)
                values (?,null,?,?,?)
                """, shops.stream().map(shop -> new Object[]{shop.id(), shop.status(), shop.buyerId(),
                "Order placed"}).toList());
    }

    public void insertOrderItems(List<NewOrderItem> items) {
        jdbc.batchUpdate("""
                insert into order_items
                    (id,shop_order_id,order_id,buyer_id,shop_id,product_id,variant_id,
                     seller_sku_snapshot,product_name_snapshot,options_snapshot,unit_price_minor,
                     quantity,discount_minor,line_total_minor,image_key_snapshot)
                values (?,?,?,?,?,?,?,?,?,?::jsonb,?,?,?,?,?)
                """, items.stream().map(item -> new Object[]{item.id(), item.shopOrderId(), item.orderId(),
                item.buyerId(), item.shopId(), item.productId(), item.variantId(), item.sellerSku(),
                item.productName(), json(item.options()), item.unitPriceMinor(), item.quantity(),
                item.discountMinor(), item.lineTotalMinor(), item.imageKey()}).toList());
    }

    public void applyInventory(List<NewOrderItem> items, Map<UUID, VariantOrderRow> lockedVariants,
                               InventoryMode mode, Instant expiresAt, Instant now) {
        if (mode == InventoryMode.RESERVE && (expiresAt == null || !expiresAt.isAfter(now))) {
            throw new IllegalArgumentException("Reserved inventory requires a future expiry");
        }
        List<Object[]> balanceArgs = new ArrayList<>();
        for (NewOrderItem item : items) {
            balanceArgs.add(new Object[]{item.quantity(), item.variantId(), item.quantity()});
        }
        String balanceSql = mode == InventoryMode.COMMIT
                ? "update inventory_balances set quantity_on_hand=quantity_on_hand-?,version=version+1 "
                    + "where variant_id=? and quantity_on_hand-quantity_reserved>=?"
                : "update inventory_balances set quantity_reserved=quantity_reserved+?,version=version+1 "
                    + "where variant_id=? and quantity_on_hand-quantity_reserved>=?";
        int[] counts = jdbc.batchUpdate(balanceSql, balanceArgs);
        for (int count : counts) if (count != 1) {
            throw new IllegalStateException("Inventory changed while locked");
        }

        jdbc.batchUpdate("""
                insert into inventory_reservations
                    (id,order_item_id,variant_id,shop_id,quantity,status,expires_at,finalized_at)
                values (?,?,?,?,?,?,?,?)
                """, items.stream().map(item -> new Object[]{UUID.randomUUID(), item.id(), item.variantId(),
                item.shopId(), item.quantity(), mode == InventoryMode.COMMIT ? "COMMITTED" : "RESERVED",
                java.sql.Timestamp.from(mode == InventoryMode.COMMIT ? now : expiresAt),
                mode == InventoryMode.COMMIT ? java.sql.Timestamp.from(now) : null}).toList());

        if (mode == InventoryMode.COMMIT) {
            jdbc.batchUpdate("""
                    insert into inventory_movements
                        (variant_id,shop_id,quantity_delta,quantity_after,reason,reference_type,
                         reference_id,performed_by,note)
                    values (?,?,?,?, 'SALE','ORDER_ITEM',?,?, 'Committed at order placement')
                    """, items.stream().map(item -> {
                VariantOrderRow before = lockedVariants.get(item.variantId());
                return new Object[]{item.variantId(), item.shopId(), -item.quantity(),
                        before.quantityOnHand() - item.quantity(), item.id(), item.buyerId()};
            }).toList());
        }
    }

    public void insertPaymentIntent(UUID orderId, String merchantReference, PaymentMethod method,
                                    String provider, long amountMinor, String currency, String status,
                                    String providerPaymentId, String checkoutUrl, Instant expiresAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into payment_intents
                    (id,order_id,merchant_reference,method,provider,provider_payment_id,amount_minor,
                     currency,status,checkout_url,expires_at)
                values (?,?,?,?,?,?,?,?,?,?,?)
                """, id, orderId, merchantReference, method.name(), provider, providerPaymentId,
                amountMinor, currency, status, checkoutUrl, timestamp(expiresAt));
        if (method == PaymentMethod.COD) {
            jdbc.update("""
                    insert into cod_collections
                        (id,payment_intent_id,order_id,shop_order_id,shop_id,expected_amount_minor,status)
                    select gen_random_uuid(),?,so.order_id,so.id,so.shop_id,so.total_minor,'AWAITING_COLLECTION'
                    from shop_orders so where so.order_id=?
                    """, id, orderId);
            jdbc.update("""
                    insert into cod_collection_events
                        (id,cod_collection_id,from_status,to_status,reason,occurred_at)
                    select gen_random_uuid(),id,null,'AWAITING_COLLECTION','COD order placed',now()
                    from cod_collections where payment_intent_id=?
                    """, id);
        }
    }

    public Optional<OrderResponse> order(UUID buyerId, UUID orderId) {
        Optional<OrderRow> order = jdbc.query("""
                select id,order_number,buyer_id,currency,recipient_snapshot::text,payment_method,status,
                       items_subtotal_minor,shipping_fee_minor,discount_total_minor,grand_total_minor,
                       buyer_note,placed_at,paid_at,completed_at,cancelled_at
                from orders where id=? and buyer_id=?
                """, this::mapOrder, orderId, buyerId).stream().findFirst();
        return order.map(this::assemble);
    }

    /** Admin/support lookup is explicitly permission-guarded by the calling service. */
    public Optional<OrderResponse> adminOrder(UUID orderId) {
        Optional<OrderRow> order = jdbc.query("""
                select id,order_number,buyer_id,currency,recipient_snapshot::text,payment_method,status,
                       items_subtotal_minor,shipping_fee_minor,discount_total_minor,grand_total_minor,
                       buyer_note,placed_at,paid_at,completed_at,cancelled_at
                from orders where id=?
                """, this::mapOrder, orderId).stream().findFirst();
        return order.map(this::assemble);
    }

    public List<OrderSummaryResponse> orderSummaries(UUID buyerId, int limitPlusOne, int offset) {
        return jdbc.query("""
                select o.id,o.order_number,o.status,o.payment_method,o.grand_total_minor,o.currency,o.placed_at,
                       (select count(*) from shop_orders so where so.order_id=o.id) shop_count,
                       (select count(*) from order_items oi where oi.order_id=o.id) item_count,
                       (select pi.status from payment_intents pi where pi.order_id=o.id
                        order by pi.created_at desc limit 1) payment_status,
                       """ + BUYER_CANCELLABLE_SQL + """
                        cancellable
                from orders o where o.buyer_id=? order by o.placed_at desc,o.id desc limit ? offset ?
                """, (rs, row) -> new OrderSummaryResponse(rs.getObject("id", UUID.class),
                rs.getString("order_number"), rs.getString("status"),
                PaymentMethod.valueOf(rs.getString("payment_method")), rs.getLong("grand_total_minor"),
                rs.getString("currency"), rs.getInt("shop_count"), rs.getInt("item_count"),
                rs.getString("payment_status"), instant(rs, "placed_at"), rs.getBoolean("cancellable")),
                buyerId, limitPlusOne, offset);
    }

    public Optional<PaymentResponse> paymentForBuyer(UUID buyerId, UUID paymentId) {
        return jdbc.query("""
                select pi.id,pi.order_id,pi.merchant_reference,pi.method,pi.provider,pi.amount_minor,
                       pi.currency,pi.status,pi.checkout_url,pi.expires_at,pi.paid_at,pi.created_at
                from payment_intents pi join orders o on o.id=pi.order_id
                where pi.id=? and o.buyer_id=?
                """, this::mapPaymentResponse, paymentId, buyerId).stream().findFirst();
    }

    public Optional<OrderRow> orderForUpdate(UUID buyerId, UUID orderId) {
        return jdbc.query("""
                select id,order_number,buyer_id,currency,recipient_snapshot::text,payment_method,status,
                       items_subtotal_minor,shipping_fee_minor,discount_total_minor,grand_total_minor,
                       buyer_note,placed_at,paid_at,completed_at,cancelled_at
                from orders where id=? and buyer_id=? for update
                """, this::mapOrder, orderId, buyerId).stream().findFirst();
    }

    public List<ReservationRow> reservationsForUpdate(UUID orderId) {
        return jdbc.query("""
                select r.id,r.order_item_id,r.variant_id,r.shop_id,r.quantity,r.status,
                       b.quantity_on_hand,b.quantity_reserved
                from inventory_reservations r
                join order_items oi on oi.id=r.order_item_id
                join inventory_balances b on b.variant_id=r.variant_id and b.shop_id=r.shop_id
                where oi.order_id=? order by r.variant_id for update of r,b
                """, (rs, row) -> new ReservationRow(rs.getObject("id", UUID.class),
                rs.getObject("order_item_id", UUID.class), rs.getObject("variant_id", UUID.class),
                rs.getObject("shop_id", UUID.class), rs.getInt("quantity"), rs.getString("status"),
                rs.getInt("quantity_on_hand"), rs.getInt("quantity_reserved")), orderId);
    }

    public List<ReservationRow> reservationsForShopOrderUpdate(UUID shopOrderId) {
        return jdbc.query("""
                select r.id,r.order_item_id,r.variant_id,r.shop_id,r.quantity,r.status,
                       b.quantity_on_hand,b.quantity_reserved
                from inventory_reservations r
                join order_items oi on oi.id=r.order_item_id
                join inventory_balances b on b.variant_id=r.variant_id and b.shop_id=r.shop_id
                where oi.shop_order_id=? order by r.variant_id for update of r,b
                """, (rs, row) -> new ReservationRow(rs.getObject("id", UUID.class),
                rs.getObject("order_item_id", UUID.class), rs.getObject("variant_id", UUID.class),
                rs.getObject("shop_id", UUID.class), rs.getInt("quantity"), rs.getString("status"),
                rs.getInt("quantity_on_hand"), rs.getInt("quantity_reserved")), shopOrderId);
    }

    public boolean buyerCancellable(UUID orderId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select " + BUYER_CANCELLABLE_SQL + " from orders o where o.id=?", Boolean.class, orderId));
    }

    public void releaseInventoryForCancellation(List<ReservationRow> reservations, UUID buyerId) {
        for (ReservationRow reservation : reservations) {
            if ("COMMITTED".equals(reservation.status())) {
                jdbc.update("""
                        update inventory_balances set quantity_on_hand=quantity_on_hand+?,version=version+1
                        where variant_id=?
                        """, reservation.quantity(), reservation.variantId());
                jdbc.update("""
                        insert into inventory_movements
                            (variant_id,shop_id,quantity_delta,quantity_after,reason,reference_type,
                             reference_id,performed_by,note)
                        values (?,?,?,?, 'RETURN_IN','ORDER_ITEM',?,?, 'Restocked after order cancellation')
                        """, reservation.variantId(), reservation.shopId(), reservation.quantity(),
                        reservation.quantityOnHand() + reservation.quantity(), reservation.orderItemId(), buyerId);
                jdbc.update("""
                        update inventory_reservations set status='RESTOCKED',finalized_at=now()
                        where id=? and status='COMMITTED'
                        """, reservation.id());
            } else if ("RESERVED".equals(reservation.status())) {
                jdbc.update("""
                        update inventory_balances set quantity_reserved=quantity_reserved-?,version=version+1
                        where variant_id=? and quantity_reserved>=?
                        """, reservation.quantity(), reservation.variantId(), reservation.quantity());
                jdbc.update("""
                        update inventory_reservations set status='RELEASED',finalized_at=now()
                        where id=? and status='RESERVED'
                        """, reservation.id());
            }
        }
    }

    public void commitReservedInventory(List<ReservationRow> reservations, UUID buyerId) {
        for (ReservationRow r : reservations) {
            if (!"RESERVED".equals(r.status())) throw new IllegalStateException("Inventory reservation is not payable");
            if (jdbc.update("""
                    update inventory_balances set quantity_on_hand=quantity_on_hand-?,quantity_reserved=quantity_reserved-?,version=version+1
                    where variant_id=? and quantity_on_hand>=? and quantity_reserved>=?
                    """,r.quantity(),r.quantity(),r.variantId(),r.quantity(),r.quantity())!=1) throw new IllegalStateException("Reserved inventory changed");
            if (jdbc.update("update inventory_reservations set status='COMMITTED',finalized_at=now() where id=? and status='RESERVED'",r.id())!=1)
                throw new IllegalStateException("Reservation changed concurrently");
            jdbc.update("""
                    insert into inventory_movements(variant_id,shop_id,quantity_delta,quantity_after,reason,reference_type,reference_id,performed_by,note)
                    values(?,?,?,?,'SALE','ORDER_ITEM',?,?,'Committed after verified payment')
                    """,r.variantId(),r.shopId(),-r.quantity(),r.quantityOnHand()-r.quantity(),r.orderItemId(),buyerId);
        }
    }

    public boolean reservationsComplete(UUID orderId,int count) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select (select count(*) from order_items where order_id=?)=?
                  and not exists(select 1 from order_items oi where oi.order_id=? and not exists(
                    select 1 from inventory_reservations r where r.order_item_id=oi.id
                    and r.variant_id=oi.variant_id and r.shop_id=oi.shop_id and r.quantity=oi.quantity and r.status='RESERVED'))
                """,Boolean.class,orderId,count,orderId));
    }

    public boolean paymentBlocksShop(UUID orderId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from orders o where o.id=? and o.payment_method<>'COD'
                  and not exists(select 1 from payment_intents p where p.order_id=o.id and p.status='PAID'))
                """,Boolean.class,orderId));
    }

    public void recordPrepaidCancellation(UUID orderId, UUID shopOrderId) {
        jdbc.update("""
                insert into vietqr_payment_cases(payment_intent_id,shop_order_id,case_key,reason,amount_minor)
                select p.id,so.id,'CANCELLED_SHOP_ORDER:'||so.id,'CANCELLED_PAID_ORDER',so.total_minor
                from payment_intents p join shop_orders so on so.order_id=p.order_id
                where p.order_id=? and p.method='VIETQR' and p.status='PAID' and so.status='CANCELLED'
                  and (?::uuid is null or so.id=?) and so.total_minor>0 on conflict(case_key) do nothing
                """,orderId,shopOrderId,shopOrderId);
    }

    public void cancelOrder(UUID orderId, UUID buyerId, String fromStatus, String reason) {
        releaseOrderVouchers(orderId);
        jdbc.update("""
                insert into cod_collection_events
                    (id,cod_collection_id,from_status,to_status,actor_user_id,reason,occurred_at)
                select gen_random_uuid(),id,status,'CANCELLED',?,?,now() from cod_collections
                where order_id=? and status in ('AWAITING_COLLECTION','COLLECTION_FAILED')
                """, buyerId, nullable(reason), orderId);
        jdbc.update("""
                update cod_collections set status='CANCELLED',failure_reason=null,version=version+1
                where order_id=? and status in ('AWAITING_COLLECTION','COLLECTION_FAILED')
                """, orderId);
        jdbc.update("""
                insert into order_status_history
                    (shop_order_id,from_status,to_status,actor_user_id,note)
                select id,status,'CANCELLED',?,? from shop_orders
                where order_id=? and status in ('PENDING_PAYMENT','PENDING_CONFIRMATION')
                """, buyerId, nullable(reason), orderId);
        jdbc.update("""
                update shop_orders set status='CANCELLED',cancelled_at=now()
                where order_id=? and status in ('PENDING_PAYMENT','PENDING_CONFIRMATION')
                """, orderId);
        jdbc.update("""
                update payment_intents set status='CANCELLED'
                where order_id=? and status in ('CREATED','PENDING','AWAITING_COLLECTION')
                """, orderId);
        if (jdbc.update("""
                update orders set status='CANCELLED',cancelled_at=now()
                where id=? and status=?
                """, orderId, fromStatus) != 1) {
            throw new IllegalStateException("Order state changed while locked");
        }
        insertOrderHistory(orderId, null, fromStatus, "CANCELLED", buyerId, reason);
        recordPrepaidCancellation(orderId, null);
    }

    private void releaseOrderVouchers(UUID orderId) {
        List<UUID> voucherIds = jdbc.queryForList("""
                select voucher_id from voucher_redemptions
                where order_id=? and status='APPLIED' order by voucher_id
                """, UUID.class, orderId);
        if (voucherIds.isEmpty()) return;
        jdbc.update("""
                update voucher_redemptions set status='RELEASED'
                where order_id=? and status='APPLIED'
                """, orderId);
        for (UUID voucherId : voucherIds) {
            jdbc.update("""
                    update vouchers set used_count=greatest(0,used_count-1),version=version+1 where id=?
                    """, voucherId);
        }
    }

    private OrderResponse assemble(OrderRow order) {
        List<ShopOrderRow> shopRows = shopOrders(order.id());
        Map<UUID, List<OrderItemResponse>> items = orderItems(order.id()).stream()
                .collect(java.util.stream.Collectors.groupingBy(OrderItemWithShop::shopOrderId,
                        LinkedHashMap::new, java.util.stream.Collectors.mapping(OrderItemWithShop::item,
                                java.util.stream.Collectors.toList())));
        List<ShopOrderResponse> shops = shopRows.stream().map(shop -> new ShopOrderResponse(
                shop.id(), shop.shopId(), shop.number(), shop.status(), shop.itemsSubtotalMinor(),
                shop.shippingFeeMinor(), shop.discountTotalMinor(), shop.totalMinor(),
                items.getOrDefault(shop.id(), List.of()), shipments.shipment(shop.id()).orElse(null),
                shop.returnDeadlineAt(), shop.returnable(), shop.receiptConfirmable(), shop.activeReturn())).toList();
        PaymentResponse payment = paymentByOrder(order.id()).map(this::paymentResponse).orElse(null);
        return new OrderResponse(order.id(), order.orderNumber(), order.status(), order.currency(),
                order.paymentMethod(), order.recipient(), order.itemsSubtotalMinor(), order.shippingFeeMinor(),
                order.discountTotalMinor(), order.grandTotalMinor(), order.buyerNote(), order.placedAt(),
                order.paidAt(), order.completedAt(), order.cancelledAt(), shops, orderVouchers(order.id()), payment,
                buyerCancellable(order.id()));
    }

    private List<AppliedVoucherSnapshot> orderVouchers(UUID orderId) {
        return jdbc.query("""
                select v.id voucher_id,v.shop_id,v.code,v.name,v.applies_to,vr.discount_minor
                from voucher_redemptions vr join vouchers v on v.id=vr.voucher_id
                where vr.order_id=? order by v.shop_id,v.id
                """, (rs, row) -> new AppliedVoucherSnapshot(rs.getObject("voucher_id", UUID.class),
                rs.getObject("shop_id", UUID.class), rs.getString("code"), rs.getString("name"),
                rs.getString("applies_to"), rs.getLong("discount_minor")), orderId);
    }

    private List<ShopOrderRow> shopOrders(UUID orderId) {
        return jdbc.query("""
                select so.id,so.shop_id,so.shop_order_number,so.status,so.items_subtotal_minor,so.shipping_fee_minor,
                       so.discount_total_minor,so.total_minor,
                       """ + ReceiptConfirmationPolicy.CONFIRMABLE_SQL + """
                       receipt_confirmable,active_return.id active_return_id,active_return.status active_return_status,
                       -- Người mua đã xác nhận nhận hàng thì hết quyền trả hàng (cùng quy tắc với ReturnService).
                       case when so.buyer_received_confirmed_at is null then so.claim_deadline_at end return_deadline_at,
                       (so.status in ('DELIVERED','COMPLETED','RETURNED')
                        and so.buyer_received_confirmed_at is null
                        and so.claim_deadline_at > now()
                        and exists(select 1 from order_items oi where oi.shop_order_id=so.id
                                   and oi.quantity > coalesce((select sum(ri.quantity) from return_items ri
                                        join return_requests rr on rr.id=ri.return_request_id
                                        where ri.order_item_id=oi.id and rr.status not in ('REJECTED','CANCELLED')),0)))
                       returnable
                from shop_orders so
                left join lateral (
                    select rr.id,rr.status from return_requests rr where rr.shop_order_id=so.id
                    and rr.status in """ + ReceiptConfirmationPolicy.OPEN_RETURN_STATUSES_SQL + """
                    order by rr.created_at desc,rr.id desc limit 1
                ) active_return on true
                where so.order_id=? order by so.created_at,so.id
                """, (rs, row) -> new ShopOrderRow(rs.getObject("id", UUID.class),
                rs.getObject("shop_id", UUID.class), rs.getString("shop_order_number"), rs.getString("status"),
                rs.getLong("items_subtotal_minor"), rs.getLong("shipping_fee_minor"),
                rs.getLong("discount_total_minor"), rs.getLong("total_minor"),
                nullableInstant(rs, "return_deadline_at"), rs.getBoolean("returnable"),
                rs.getBoolean("receipt_confirmable"), rs.getObject("active_return_id", UUID.class) == null ? null
                    : new ActiveReturnResponse(rs.getObject("active_return_id", UUID.class), rs.getString("active_return_status"))), orderId);
    }

    private List<OrderItemWithShop> orderItems(UUID orderId) {
        return jdbc.query("""
                select id,shop_order_id,product_id,variant_id,seller_sku_snapshot,product_name_snapshot,
                       options_snapshot::text,unit_price_minor,quantity,discount_minor,line_total_minor,image_key_snapshot
                from order_items where order_id=? order by shop_order_id,created_at,id
                """, (rs, row) -> new OrderItemWithShop(rs.getObject("shop_order_id", UUID.class),
                new OrderItemResponse(rs.getObject("id", UUID.class), rs.getObject("product_id", UUID.class),
                        rs.getObject("variant_id", UUID.class), rs.getString("seller_sku_snapshot"),
                        rs.getString("product_name_snapshot"), options(rs.getString("options_snapshot")),
                        rs.getLong("unit_price_minor"), rs.getInt("quantity"),
                        rs.getLong("discount_minor"), rs.getLong("line_total_minor"),
                        assetUrls.publicUrl(rs.getString("image_key_snapshot")))), orderId);
    }

    private Optional<PaymentRow> paymentByOrder(UUID orderId) {
        return jdbc.query("""
                select id,order_id,merchant_reference,method,provider,amount_minor,currency,status,
                       checkout_url,expires_at,paid_at,created_at from payment_intents
                where order_id=? order by created_at desc limit 1
                """, this::mapPayment, orderId).stream().findFirst();
    }

    private void insertOrderHistory(UUID orderId, UUID shopOrderId, String fromStatus, String toStatus,
                                    UUID actor, String note) {
        jdbc.update("""
                insert into order_status_history
                    (order_id,shop_order_id,from_status,to_status,actor_user_id,note)
                values (?,?,?,?,?,?)
                """, orderId, shopOrderId, fromStatus, toStatus, actor, nullable(note));
    }

    private IdempotencyRow mapIdempotency(ResultSet rs, int row) throws SQLException {
        return new IdempotencyRow(rs.getObject("buyer_id", UUID.class), rs.getString("idempotency_key"),
                rs.getString("request_hash"), rs.getObject("order_id", UUID.class),
                instant(rs, "created_at"), instant(rs, "expires_at"));
    }

    private VariantOrderRow mapVariant(ResultSet rs, int row) throws SQLException {
        return new VariantOrderRow(rs.getObject("variant_id", UUID.class), rs.getObject("product_id", UUID.class),
                rs.getObject("shop_id", UUID.class), rs.getLong("price_minor"), rs.getString("variant_status"),
                rs.getString("product_status"), rs.getString("shop_status"), rs.getInt("quantity_on_hand"),
                rs.getInt("quantity_reserved"));
    }

    private OrderRow mapOrder(ResultSet rs, int row) throws SQLException {
        try {
            return new OrderRow(rs.getObject("id", UUID.class), rs.getString("order_number"),
                    rs.getObject("buyer_id", UUID.class), rs.getString("currency"),
                    mapper.readValue(rs.getString("recipient_snapshot"), RecipientSnapshot.class),
                    PaymentMethod.valueOf(rs.getString("payment_method")), rs.getString("status"),
                    rs.getLong("items_subtotal_minor"), rs.getLong("shipping_fee_minor"),
                    rs.getLong("discount_total_minor"), rs.getLong("grand_total_minor"),
                    rs.getString("buyer_note"), instant(rs, "placed_at"), nullableInstant(rs, "paid_at"),
                    nullableInstant(rs, "completed_at"), nullableInstant(rs, "cancelled_at"));
        } catch (JacksonException ex) {
            throw new IllegalStateException("Invalid order recipient snapshot", ex);
        }
    }

    private PaymentRow mapPayment(ResultSet rs, int row) throws SQLException {
        return new PaymentRow(rs.getObject("id", UUID.class), rs.getObject("order_id", UUID.class),
                rs.getString("merchant_reference"), PaymentMethod.valueOf(rs.getString("method")),
                rs.getString("provider"), rs.getLong("amount_minor"), rs.getString("currency"),
                rs.getString("status"), rs.getString("checkout_url"), nullableInstant(rs, "expires_at"),
                nullableInstant(rs, "paid_at"), instant(rs, "created_at"));
    }

    private PaymentResponse mapPaymentResponse(ResultSet rs, int row) throws SQLException {
        return paymentResponse(mapPayment(rs, row));
    }

    private PaymentResponse paymentResponse(PaymentRow row) {
        return new PaymentResponse(row.id(), row.orderId(), row.merchantReference(), row.method(), row.provider(),
                row.amountMinor(), row.currency(), row.status(), row.checkoutUrl(), row.expiresAt(),
                row.paidAt(), row.createdAt());
    }

    private Map<String, String> options(String json) {
        try { return mapper.readValue(json, new TypeReference<>() { }); }
        catch (JacksonException ex) { throw new IllegalStateException("Invalid order options snapshot", ex); }
    }

    private String json(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (JacksonException ex) { throw new IllegalStateException("Order snapshot is not serializable", ex); }
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column).toInstant();
    }

    private static Instant nullableInstant(ResultSet rs, String column) throws SQLException {
        java.sql.Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static java.sql.Timestamp timestamp(Instant value) {
        return value == null ? null : java.sql.Timestamp.from(value);
    }

    private static String nullable(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    public record IdempotencyRow(UUID buyerId, String key, String requestHash, UUID orderId,
                                 Instant createdAt, Instant expiresAt) { }
    public record VariantOrderRow(UUID variantId, UUID productId, UUID shopId, long priceMinor,
                                  String variantStatus, String productStatus, String shopStatus,
                                  int quantityOnHand, int quantityReserved) {
        public int availableQuantity() { return quantityOnHand - quantityReserved; }
        public boolean sellable() {
            return "ACTIVE".equals(variantStatus) && "ACTIVE".equals(productStatus) && "ACTIVE".equals(shopStatus);
        }
    }
    public record NewOrder(UUID id, String orderNumber, UUID buyerId, String currency,
                           RecipientSnapshot recipient, PaymentMethod paymentMethod, String status,
                           long itemsSubtotalMinor, long shippingFeeMinor, long discountTotalMinor,
                           long grandTotalMinor, String buyerNote) { }
    public record NewShopOrder(UUID id, UUID orderId, UUID shopId, String shopOrderNumber, String status,
                               long itemsSubtotalMinor, long shippingFeeMinor, long discountTotalMinor,
                               long totalMinor, UUID buyerId, ShippingPlan shippingPlan) { }
    public record NewOrderItem(UUID id, UUID shopOrderId, UUID orderId, UUID buyerId, UUID shopId,
                               UUID productId, UUID variantId, String sellerSku, String productName,
                               Map<String, String> options, long unitPriceMinor, int quantity,
                               long discountMinor, long lineTotalMinor, String imageKey) { }
    public record OrderRow(UUID id, String orderNumber, UUID buyerId, String currency,
                           RecipientSnapshot recipient, PaymentMethod paymentMethod, String status,
                           long itemsSubtotalMinor, long shippingFeeMinor, long discountTotalMinor,
                           long grandTotalMinor, String buyerNote, Instant placedAt, Instant paidAt,
                           Instant completedAt, Instant cancelledAt) { }
    public record PaymentRow(UUID id, UUID orderId, String merchantReference, PaymentMethod method,
                             String provider, long amountMinor, String currency, String status,
                             String checkoutUrl, Instant expiresAt, Instant paidAt, Instant createdAt) { }
    public record ReservationRow(UUID id, UUID orderItemId, UUID variantId, UUID shopId, int quantity,
                                 String status, int quantityOnHand, int quantityReserved) { }
    private record ShopOrderRow(UUID id, UUID shopId, String number, String status,
                                long itemsSubtotalMinor, long shippingFeeMinor,
                                long discountTotalMinor, long totalMinor,
                                Instant returnDeadlineAt, boolean returnable,
                                boolean receiptConfirmable, ActiveReturnResponse activeReturn) { }
    private record OrderItemWithShop(UUID shopOrderId, OrderItemResponse item) { }
}
