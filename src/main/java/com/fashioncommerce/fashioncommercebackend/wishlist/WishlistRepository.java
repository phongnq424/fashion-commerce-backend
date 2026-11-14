package com.fashioncommerce.fashioncommercebackend.wishlist;

import com.fashioncommerce.fashioncommercebackend.common.asset.AssetUrlResolver;
import com.fashioncommerce.fashioncommercebackend.wishlist.WishlistDtos.WishlistItemResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class WishlistRepository {
    private static final String ITEM_SELECT = """
            select p.id product_id,p.shop_id,p.name product_name,p.slug product_slug,
                   image.storage_key primary_image_key,prices.min_price,prices.max_price,
                   (p.status='ACTIVE' and s.status='ACTIVE' and prices.active_variant_count>0) available,
                   wi.created_at added_at
            from wishlists w
            join wishlist_items wi on wi.wishlist_id=w.id
            join products p on p.id=wi.product_id
            join shops s on s.id=p.shop_id
            left join lateral (
                select min(v.price_minor) filter (where v.status='ACTIVE') min_price,
                       max(v.price_minor) filter (where v.status='ACTIVE') max_price,
                       count(*) filter (where v.status='ACTIVE') active_variant_count
                from product_variants v where v.product_id=p.id
            ) prices on true
            left join lateral (
                select i.storage_key from product_images i where i.product_id=p.id
                order by (i.variant_id is null) desc,i.is_primary desc,i.sort_order,i.created_at limit 1
            ) image on true
            """;

    private final JdbcTemplate jdbc;
    private final AssetUrlResolver assetUrls;

    public WishlistRepository(JdbcTemplate jdbc, AssetUrlResolver assetUrls) {
        this.jdbc = jdbc;
        this.assetUrls = assetUrls;
    }

    public List<WishlistItemResponse> items(UUID userId, int limitPlusOne, int offset) {
        return jdbc.query(ITEM_SELECT + """
                where w.user_id=? order by wi.created_at desc,wi.product_id desc limit ? offset ?
                """, this::mapItem, userId, limitPlusOne, offset);
    }

    public boolean addableProduct(UUID productId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(
                    select 1 from products p join shops s on s.id=p.shop_id
                    where p.id=? and p.status='ACTIVE' and s.status='ACTIVE'
                      and exists(select 1 from product_variants v
                                 where v.product_id=p.id and v.status='ACTIVE'))
                """, Boolean.class, productId));
    }

    public UUID ensureWishlist(UUID userId) {
        jdbc.update("""
                insert into wishlists (id,user_id) values (?,?) on conflict (user_id) do nothing
                """, UUID.randomUUID(), userId);
        return jdbc.queryForObject("select id from wishlists where user_id=?", UUID.class, userId);
    }

    public void add(UUID wishlistId, UUID productId) {
        jdbc.update("""
                insert into wishlist_items (wishlist_id,product_id) values (?,?)
                on conflict (wishlist_id,product_id) do nothing
                """, wishlistId, productId);
    }

    public Optional<WishlistItemResponse> item(UUID userId, UUID productId) {
        return jdbc.query(ITEM_SELECT + " where w.user_id=? and wi.product_id=?",
                this::mapItem, userId, productId).stream().findFirst();
    }

    public void remove(UUID userId, UUID productId) {
        jdbc.update("""
                delete from wishlist_items wi using wishlists w
                where wi.wishlist_id=w.id and w.user_id=? and wi.product_id=?
                """, userId, productId);
    }

    private WishlistItemResponse mapItem(ResultSet rs, int row) throws SQLException {
        String imageKey = rs.getString("primary_image_key");
        return new WishlistItemResponse(rs.getObject("product_id", UUID.class),
                rs.getObject("shop_id", UUID.class), rs.getString("product_name"),
                rs.getString("product_slug"), imageKey, assetUrls.publicUrl(imageKey),
                nullableLong(rs, "min_price"), nullableLong(rs, "max_price"),
                rs.getBoolean("available"), instant(rs, "added_at"));
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column).toInstant();
    }
}
