package com.fashioncommerce.fashioncommercebackend.commerce.completion;

import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository.ShopOrderStateRow;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Order completion is separate from delivery. A carrier-delivered shop order (DELIVERED) becomes
 * COMPLETED only when the buyer confirms receipt or the claim window ends with no open return.
 */
@Service
public class OrderCompletionService {
    static final String OPEN_RETURN = """
            exists(select 1 from return_requests rr where rr.shop_order_id=so.id
                   and rr.status in ('REQUESTED','APPROVED','RETURNING','RECEIVED'))
            """;

    private final JdbcTemplate jdbc;
    private final ShopOrderRepository orders;
    private final NotificationRepository notifications;
    private final ClaimWindowPolicy claimWindow;
    private final TransactionTemplate transactions;

    public OrderCompletionService(JdbcTemplate jdbc, ShopOrderRepository orders, NotificationRepository notifications,
                                  ClaimWindowPolicy claimWindow, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.orders = orders;
        this.notifications = notifications;
        this.claimWindow = claimWindow;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'order.confirm_received_own', #buyerId)")
    public void confirmReceived(UUID buyerId, UUID orderId, UUID shopOrderId) {
        Target target = jdbc.query("""
                select so.shop_id,so.status,so.buyer_received_confirmed_at is not null confirmed,
                       """ + OPEN_RETURN + """
                        open_return
                from shop_orders so join orders o on o.id=so.order_id
                where so.id=? and so.order_id=? and o.buyer_id=?
                """, (rs, row) -> new Target(rs.getObject("shop_id", UUID.class), rs.getString("status"),
                rs.getBoolean("confirmed"), rs.getBoolean("open_return")), shopOrderId, orderId, buyerId)
                .stream().findFirst().orElseThrow(() ->
                        new ApiException(HttpStatus.NOT_FOUND, "SHOP_ORDER_NOT_FOUND", "Shop order not found"));
        ShopOrderStateRow order = orders.forUpdate(target.shopId(), shopOrderId).orElseThrow();
        if ("COMPLETED".equals(order.status()) && target.confirmed()) return;
        if (!"DELIVERED".equals(order.status())) throw new ApiException(HttpStatus.CONFLICT,
                "SHOP_ORDER_NOT_DELIVERED", "Only carrier-delivered orders can be confirmed as received");
        if (hasOpenClaim(shopOrderId)) throw new ApiException(HttpStatus.CONFLICT, "RETURN_IN_PROGRESS",
                "Finish or cancel the open return request first");
        jdbc.update("update shop_orders set buyer_received_confirmed_at=now() where id=? and buyer_received_confirmed_at is null",
                shopOrderId);
        complete(order, buyerId, "Buyer confirmed receipt");
    }

    /** System job: completes delivered shop orders whose claim window has ended. Returns how many. */
    public int completeExpired() {
        Long override = claimWindow.overrideSeconds();
        String window = override == null
                ? "make_interval(days => coalesce(ss.return_window_days,7))"
                : "make_interval(secs => " + override + ")";
        List<Candidate> due = jdbc.query("""
                select so.id,so.shop_id from shop_orders so
                join shipments sh on sh.shop_order_id=so.id and sh.status='DELIVERED' and sh.delivered_at is not null
                left join shop_settings ss on ss.shop_id=so.shop_id
                where so.status='DELIVERED'
                """ + " and sh.delivered_at + " + window + " <= now() and not " + OPEN_RETURN
                + " order by sh.delivered_at limit 200", (rs, row) -> new Candidate(rs.getObject("id", UUID.class), rs.getObject("shop_id", UUID.class)));
        int completed = 0;
        for (Candidate candidate : due) {
            Boolean done = transactions.execute(status -> {
                ShopOrderStateRow order = orders.forUpdate(candidate.shopId(), candidate.id()).orElse(null);
                if (order == null || !"DELIVERED".equals(order.status())) return false;
                if (hasOpenClaim(candidate.id())) return false;
                complete(order, null, "Claim window ended");
                return true;
            });
            if (Boolean.TRUE.equals(done)) completed++;
        }
        return completed;
    }

    private boolean hasOpenClaim(UUID shopOrderId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from return_requests where shop_order_id=?
                    and status in ('REQUESTED','APPROVED','RETURNING','RECEIVED'))
                or exists(select 1 from shipping_disputes d join shipments sh on sh.id=d.shipment_id
                    where sh.shop_order_id=? and d.status='OPEN')
                """, Boolean.class, shopOrderId, shopOrderId));
    }

    private void complete(ShopOrderStateRow order, UUID actor, String note) {
        orders.transition(order, "COMPLETED", actor, note);
        orders.synchronizeOrder(order.orderId(), actor, note);
        notifications.create(order.buyerId(), "ORDER_COMPLETED", "Đơn hàng đã hoàn tất",
                "Cảm ơn bạn đã mua sắm. Bạn có thể đánh giá sản phẩm.", Map.of(
                        "orderId", order.orderId().toString(), "shopOrderId", order.id().toString(),
                        "shopId", order.shopId().toString(), "status", "COMPLETED"));
    }

    private record Target(UUID shopId, String status, boolean confirmed, boolean openReturn) { }
    private record Candidate(UUID id, UUID shopId) { }
}
