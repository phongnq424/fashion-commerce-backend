package com.fashioncommerce.fashioncommercebackend.review;

import com.fashioncommerce.fashioncommercebackend.review.ReviewDtos.*;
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
public class ReviewRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    private final com.fashioncommerce.fashioncommercebackend.common.asset.AssetUrlResolver assetUrls;

    public ReviewRepository(JdbcTemplate jdbc, ObjectMapper mapper,
                            com.fashioncommerce.fashioncommercebackend.common.asset.AssetUrlResolver assetUrls) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.assetUrls = assetUrls;
    }

    public Optional<EligibleItem> eligibleItem(UUID buyerId, UUID orderItemId) {
        return jdbc.query("""
                select oi.id,oi.buyer_id,oi.product_id,oi.shop_id
                from order_items oi join shop_orders so on so.id=oi.shop_order_id
                where oi.id=? and oi.buyer_id=? and so.status in ('DELIVERED','COMPLETED')
                  and not exists (select 1 from product_reviews r where r.order_item_id=oi.id)
                """, (rs, row) -> new EligibleItem(rs.getObject("id", UUID.class),
                rs.getObject("buyer_id", UUID.class), rs.getObject("product_id", UUID.class),
                rs.getObject("shop_id", UUID.class)), orderItemId, buyerId).stream().findFirst();
    }

    public boolean ownsDeliveredItem(UUID buyerId, UUID orderItemId) {
        Boolean found = jdbc.queryForObject("""
                select exists (
                    select 1 from order_items oi join shop_orders so on so.id=oi.shop_order_id
                    where oi.id=? and oi.buyer_id=? and so.status in ('DELIVERED','COMPLETED','RETURNED')
                )
                """, Boolean.class, orderItemId, buyerId);
        return Boolean.TRUE.equals(found);
    }

    public UUID create(EligibleItem item, ReviewRequest request) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into product_reviews
                    (id,order_item_id,buyer_id,product_id,shop_id,rating,title,body,media_keys)
                values (?,?,?,?,?,?,?,?,?::jsonb)
                """, id, item.orderItemId(), item.buyerId(), item.productId(), item.shopId(), request.rating(),
                nullable(request.title()), nullable(request.body()), json(media(request.mediaKeys())));
        return id;
    }

    /** Thành viên đang hoạt động của shop có quyền trả lời đánh giá (chủ shop và nhân viên). */
    public List<UUID> reviewRecipients(UUID shopId) {
        return jdbc.queryForList("""
                select distinct u.id from users u
                join shop_members sm on sm.user_id = u.id
                join shops s on s.id = sm.shop_id
                join shop_member_roles smr on smr.member_id = sm.id
                join roles r on r.id = smr.role_id and r.scope = smr.scope
                join role_permissions rp on rp.role_id = r.id and rp.scope = r.scope
                join permissions p on p.id = rp.permission_id and p.scope = rp.scope
                join features f on f.id = p.feature_id and f.scope = p.scope
                where s.id = ? and u.status = 'ACTIVE' and s.status = 'ACTIVE' and sm.status = 'ACTIVE'
                  and r.scope = 'SHOP' and r.is_active and f.is_active and p.code = 'shop.reviews.reply'
                """, UUID.class, shopId);
    }

    public Optional<ReviewState> ownForUpdate(UUID buyerId, UUID reviewId) {
        return jdbc.query("""
                select id,buyer_id,shop_id,status from product_reviews
                where id=? and buyer_id=? for update
                """, (rs, row) -> new ReviewState(rs.getObject("id", UUID.class),
                rs.getObject("buyer_id", UUID.class), rs.getObject("shop_id", UUID.class),
                rs.getString("status")), reviewId, buyerId).stream().findFirst();
    }

    public Optional<ReviewState> shopForUpdate(UUID shopId, UUID reviewId) {
        return jdbc.query("""
                select id,buyer_id,shop_id,status from product_reviews
                where id=? and shop_id=? for update
                """, (rs, row) -> new ReviewState(rs.getObject("id", UUID.class),
                rs.getObject("buyer_id", UUID.class), rs.getObject("shop_id", UUID.class),
                rs.getString("status")), reviewId, shopId).stream().findFirst();
    }

    public void update(UUID reviewId, ReviewRequest request) {
        jdbc.update("""
                update product_reviews set rating=?,title=?,body=?,media_keys=?::jsonb where id=?
                """, request.rating(), nullable(request.title()), nullable(request.body()),
                json(media(request.mediaKeys())), reviewId);
    }

    public void reply(UUID reviewId, String reply) {
        jdbc.update("""
                update product_reviews set seller_reply=?,seller_replied_at=now() where id=?
                """, reply.strip(), reviewId);
    }

    public Optional<ReviewResponse> review(UUID reviewId) {
        return jdbc.query(BASE_SELECT + " where r.id=?", this::map, reviewId).stream().findFirst();
    }

    public List<ReviewResponse> publicReviews(UUID productId, int limitPlusOne, int offset) {
        return publicReviews(productId, null, limitPlusOne, offset);
    }

    public List<ReviewResponse> publicReviews(UUID productId, Integer rating, int limitPlusOne, int offset) {
        String filter = rating == null ? "" : " and r.rating=?";
        List<Object> args = new ArrayList<>(List.of(productId));
        if (rating != null) args.add(rating);
        args.add(limitPlusOne);
        args.add(offset);
        return jdbc.query(BASE_SELECT + " where r.product_id=? and r.status='PUBLISHED'" + filter
                + " order by r.created_at desc,r.id desc limit ? offset ?", this::map, args.toArray());
    }

    public List<ReviewResponse> ownForOrder(UUID buyerId, UUID orderId) {
        return jdbc.query(BASE_SELECT + """
                 where r.buyer_id=? and exists
                     (select 1 from order_items oi where oi.id=r.order_item_id and oi.order_id=? and oi.buyer_id=?)
                 order by r.created_at,r.id
                """, this::map, buyerId, orderId, buyerId);
    }

    public boolean publicShopExists(UUID shopId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from shops where id=? and status='ACTIVE')", Boolean.class, shopId));
    }

    public List<ReviewResponse> publicShopReviews(UUID shopId, Integer rating, int limitPlusOne, int offset) {
        if (rating == null) {
            return jdbc.query(BASE_SELECT + """
                     where r.shop_id=? and r.status='PUBLISHED'
                     order by r.created_at desc,r.id desc limit ? offset ?
                    """, this::map, shopId, limitPlusOne, offset);
        }
        return jdbc.query(BASE_SELECT + """
                 where r.shop_id=? and r.status='PUBLISHED' and r.rating=?
                 order by r.created_at desc,r.id desc limit ? offset ?
                """, this::map, shopId, rating, limitPlusOne, offset);
    }

    public ReviewSummaryResponse summary(UUID productId) { return summaryFor("product_id", productId); }
    public ReviewSummaryResponse shopSummary(UUID shopId) { return summaryFor("shop_id", shopId); }

    private ReviewSummaryResponse summaryFor(String column, UUID id) {
        return jdbc.query("select count(*) review_count,coalesce(avg(rating),0) average_rating,"
                + "count(*) filter(where rating=1) star1,count(*) filter(where rating=2) star2,"
                + "count(*) filter(where rating=3) star3,count(*) filter(where rating=4) star4,"
                + "count(*) filter(where rating=5) star5 from product_reviews where " + column
                + "=? and status='PUBLISHED'", (rs, row) -> new ReviewSummaryResponse(rs.getLong("review_count"),
                rs.getDouble("average_rating"), Map.of(1, rs.getLong("star1"), 2, rs.getLong("star2"),
                3, rs.getLong("star3"), 4, rs.getLong("star4"), 5, rs.getLong("star5"))), id).getFirst();
    }

    private ReviewResponse map(ResultSet rs, int row) throws SQLException {
        List<String> mediaKeys = strings(rs.getString("media_keys"));
        return new ReviewResponse(rs.getObject("id", UUID.class), rs.getObject("order_item_id", UUID.class),
                rs.getObject("product_id", UUID.class), rs.getObject("shop_id", UUID.class),
                rs.getInt("rating"), rs.getString("title"), rs.getString("body"),
                mediaKeys, rs.getString("display_name"),
                rs.getString("seller_reply"), nullableInstant(rs, "seller_replied_at"),
                instant(rs, "created_at"), instant(rs, "updated_at"), rs.getString("status"),
                rs.getString("product_name"), assetUrls.publicUrl(rs.getString("image_key")),
                mediaKeys.stream().map(assetUrls::publicUrl).toList());
    }

    private List<String> strings(String value) {
        try { return mapper.readValue(value, new TypeReference<>() { }); }
        catch (JacksonException ex) { throw new IllegalStateException("Invalid review media JSON", ex); }
    }

    private String json(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (JacksonException ex) { throw new IllegalArgumentException("Review media is not serializable", ex); }
    }

    private static List<String> media(List<String> values) {
        if (values == null) return List.of();
        return values.stream().map(String::strip).distinct().toList();
    }

    private static String nullable(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column).toInstant();
    }

    private static Instant nullableInstant(ResultSet rs, String column) throws SQLException {
        var value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static final String BASE_SELECT = """
            select r.id,r.order_item_id,r.product_id,r.shop_id,r.rating,r.title,r.body,
                   r.media_keys::text,u.display_name,r.seller_reply,r.seller_replied_at,
                   r.created_at,r.updated_at,r.status,p.name product_name,
                   (select i.storage_key from product_images i where i.product_id=r.product_id
                    order by i.is_primary desc,i.sort_order,i.created_at limit 1) image_key
            from product_reviews r join users u on u.id=r.buyer_id join products p on p.id=r.product_id
            """;

    public record EligibleItem(UUID orderItemId, UUID buyerId, UUID productId, UUID shopId) { }
    public record ReviewState(UUID id, UUID buyerId, UUID shopId, String status) { }
}
