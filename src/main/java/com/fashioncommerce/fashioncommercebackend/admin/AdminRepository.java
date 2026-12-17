package com.fashioncommerce.fashioncommercebackend.admin;

import com.fashioncommerce.fashioncommercebackend.admin.AdminDtos.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.sql.*;
import java.time.Instant;
import java.util.*;

@Repository
public class AdminRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    public AdminRepository(JdbcTemplate jdbc, ObjectMapper mapper) { this.jdbc = jdbc; this.mapper = mapper; }

    public List<UserSummary> users(String query, String status, String role, int limit, int offset) {
        String term = like(query);
        return jdbc.query("""
                select u.id,u.email,u.phone,u.display_name,u.status,u.version,u.last_login_at,u.created_at,
                       coalesce((select string_agg(r.code, ',' order by r.code)
                         from user_platform_roles upr join roles r on r.id=upr.role_id
                         where upr.user_id=u.id and r.scope='PLATFORM'),'') roles
                from users u
                where (cast(? as text) is null or u.status=?)
                  and (cast(? as text) is null or lower(u.email) like ? escape '\\'
                       or lower(u.display_name) like ? escape '\\' or u.phone like ? escape '\\')
                  and (cast(? as text) is null or exists(select 1 from user_platform_roles upr join roles r on r.id=upr.role_id
                                           where upr.user_id=u.id and r.code=? and r.scope='PLATFORM'))
                order by u.created_at desc,u.id desc limit ? offset ?
                """, (rs, row) -> new UserSummary(rs.getObject("id", UUID.class), rs.getString("email"),
                rs.getString("phone"), rs.getString("display_name"), rs.getString("status"),
                rs.getLong("version"), list(rs.getString("roles")), nullableInstant(rs, "last_login_at"),
                instant(rs, "created_at")), status, status, term, term, term, term, role, role, limit, offset);
    }

    public Optional<UserDetail> user(UUID id) {
        return jdbc.query("""
                select u.id,u.email,u.phone,u.display_name,u.status,u.status_reason,u.status_changed_by,
                       u.status_changed_at,u.version,u.email_verified_at,u.phone_verified_at,u.last_login_at,
                       u.created_at,coalesce((select string_agg(r.code, ',' order by r.code)
                         from user_platform_roles upr join roles r on r.id=upr.role_id
                         where upr.user_id=u.id and r.scope='PLATFORM'),'') roles
                from users u where u.id=?
                """, this::mapUserDetail, id).stream().findFirst();
    }

    public Optional<UserState> lockUser(UUID id) {
        return jdbc.query("select id,status,version from users where id=? for update",
                (rs, row) -> new UserState(rs.getObject("id", UUID.class), rs.getString("status"),
                        rs.getLong("version")), id).stream().findFirst();
    }

    public boolean changeUserStatus(UUID id, String from, String to, String reason, UUID actor, long version) {
        return jdbc.update("""
                update users set status=?,status_reason=?,status_changed_by=?,status_changed_at=now(),version=version+1
                where id=? and status=? and version=?
                """, to, "ACTIVE".equals(to) ? null : reason, actor, id, from, version) == 1;
    }

    public void revokeUserSessions(UUID userId, UUID actor, String reason) {
        jdbc.update("""
                update user_sessions set revoked_at=now(),revoked_by=?,revoked_reason=?
                where user_id=? and revoked_at is null
                """, actor, reason, userId);
    }

    public boolean hasRole(UUID userId, String roleCode) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from user_platform_roles upr join roles r on r.id=upr.role_id
                              where upr.user_id=? and r.code=? and r.scope='PLATFORM')
                """, Boolean.class, userId, roleCode));
    }

    public int activeAdminsExcept(UUID excludedUserId) {
        return Optional.ofNullable(jdbc.queryForObject("""
                select count(distinct u.id) from users u
                join user_platform_roles upr on upr.user_id=u.id
                join roles r on r.id=upr.role_id
                where u.status='ACTIVE' and r.code='PLATFORM_ADMIN' and r.scope='PLATFORM'
                  and r.is_active and u.id<>?
                """, Integer.class, excludedUserId)).orElse(0);
    }

    /** Serializes the small set of operations that could otherwise remove the final active admin. */
    public void lockAdminLifecycle() {
        jdbc.execute("select pg_advisory_xact_lock(731904221)");
    }

    public List<PermissionResponse> permissions() {
        return jdbc.query("""
                select p.id,f.code feature_code,p.code,p.description
                from permissions p join features f on f.id=p.feature_id and f.scope=p.scope
                where p.scope='PLATFORM' and f.is_active order by f.display_order,f.code,p.code
                """, (rs, row) -> new PermissionResponse(rs.getObject("id", UUID.class),
                rs.getString("feature_code"), rs.getString("code"), rs.getString("description")));
    }

    public List<RoleResponse> roles() {
        return jdbc.query("""
                select r.id,r.code,r.name,r.description,r.is_system,r.is_active,r.version,
                       coalesce(string_agg(p.code, ',' order by p.code) filter (where p.id is not null),'') permissions
                from roles r left join role_permissions rp on rp.role_id=r.id and rp.scope=r.scope
                left join permissions p on p.id=rp.permission_id and p.scope=rp.scope
                where r.scope='PLATFORM' group by r.id order by r.is_system desc,r.code
                """, this::mapRole);
    }

    public Optional<RoleResponse> role(UUID id) {
        return jdbc.query("""
                select r.id,r.code,r.name,r.description,r.is_system,r.is_active,r.version,
                       coalesce(string_agg(p.code, ',' order by p.code) filter (where p.id is not null),'') permissions
                from roles r left join role_permissions rp on rp.role_id=r.id and rp.scope=r.scope
                left join permissions p on p.id=rp.permission_id and p.scope=rp.scope
                where r.id=? and r.scope='PLATFORM' group by r.id
                """, this::mapRole, id).stream().findFirst();
    }

    public boolean roleCodeExists(String code) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from roles where code=?)", Boolean.class, code));
    }

    public Optional<RoleState> lockRole(UUID id) {
        return jdbc.query("""
                select id,code,is_system,is_active,version from roles
                where id=? and scope='PLATFORM' for update
                """, (rs, row) -> new RoleState(rs.getObject("id", UUID.class), rs.getString("code"),
                rs.getBoolean("is_system"), rs.getBoolean("is_active"), rs.getLong("version")), id)
                .stream().findFirst();
    }

    public UUID createRole(String code, String name, String description) {
        return jdbc.queryForObject("""
                insert into roles (code,name,description,scope,is_system,is_active)
                values (?,?,?,'PLATFORM',false,true) returning id
                """, UUID.class, code, name, nullable(description));
    }

    public boolean updateRole(UUID id, String name, String description, long version) {
        return jdbc.update("""
                update roles set name=?,description=?,version=version+1 where id=? and version=? and not is_system
                """, name, nullable(description), id, version) == 1;
    }

    public boolean setRoleActive(UUID id, boolean active, long version) {
        return jdbc.update("""
                update roles set is_active=?,version=version+1 where id=? and version=? and not is_system
                """, active, id, version) == 1;
    }

    public int platformPermissionCount(Collection<UUID> ids) {
        if (ids.isEmpty()) return 0;
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        return Optional.ofNullable(jdbc.queryForObject("select count(*) from permissions p join features f on f.id=p.feature_id " +
                "where p.scope='PLATFORM' and f.is_active and p.id in (" + placeholders + ")",
                Integer.class, ids.toArray())).orElse(0);
    }

    public void replacePermissions(UUID roleId, Collection<UUID> permissionIds) {
        jdbc.update("delete from role_permissions where role_id=?", roleId);
        if (!permissionIds.isEmpty()) jdbc.batchUpdate("""
                insert into role_permissions (role_id,permission_id,scope) values (?,?,'PLATFORM')
                """, permissionIds.stream().map(id -> new Object[]{roleId, id}).toList());
    }

    public boolean bumpRoleVersion(UUID id, long version) {
        return jdbc.update("update roles set version=version+1 where id=? and version=? and not is_system", id, version) == 1;
    }

    public Optional<RoleState> activeRole(UUID roleId) {
        return jdbc.query("""
                select id,code,is_system,is_active,version from roles
                where id=? and scope='PLATFORM' and is_active
                """, (rs, row) -> new RoleState(rs.getObject("id", UUID.class), rs.getString("code"),
                rs.getBoolean("is_system"), rs.getBoolean("is_active"), rs.getLong("version")), roleId)
                .stream().findFirst();
    }

    public boolean assignRole(UUID userId, UUID roleId, UUID actor) {
        return jdbc.update("""
                insert into user_platform_roles (user_id,role_id,scope,assigned_by)
                values (?,?,'PLATFORM',?) on conflict do nothing
                """, userId, roleId, actor) == 1;
    }
    public boolean removeRole(UUID userId, UUID roleId) {
        return jdbc.update("delete from user_platform_roles where user_id=? and role_id=?", userId, roleId) == 1;
    }

    public List<OrderSummary> orders(String query, String status, UUID buyerId, int limit, int offset) {
        String term = like(query);
        return jdbc.query("""
                select o.id,o.order_number,o.buyer_id,u.email buyer_email,o.status,o.payment_method,
                       o.grand_total_minor,o.currency,
                       (select count(*)::int from shop_orders so where so.order_id=o.id) shop_count,
                       (select count(*)::int from order_items oi where oi.order_id=o.id) item_count,
                       (select pi.status from payment_intents pi where pi.order_id=o.id
                        order by pi.created_at desc limit 1) payment_status,o.placed_at
                from orders o join users u on u.id=o.buyer_id
                where (cast(? as text) is null or o.status=?) and (cast(? as uuid) is null or o.buyer_id=?)
                  and (cast(? as text) is null or lower(o.order_number) like ? escape '\\'
                       or lower(u.email) like ? escape '\\')
                order by o.placed_at desc,o.id desc limit ? offset ?
                """, (rs, row) -> new OrderSummary(rs.getObject("id", UUID.class), rs.getString("order_number"),
                rs.getObject("buyer_id", UUID.class), rs.getString("buyer_email"), rs.getString("status"),
                rs.getString("payment_method"), rs.getLong("grand_total_minor"), rs.getString("currency"),
                rs.getInt("shop_count"), rs.getInt("item_count"), rs.getString("payment_status"),
                instant(rs, "placed_at")), status, status, buyerId, buyerId, term, term, term, limit, offset);
    }

    public Optional<OrderBuyer> orderBuyer(UUID orderId) {
        return jdbc.query("""
                select o.buyer_id,u.email from orders o join users u on u.id=o.buyer_id where o.id=?
                """, (rs, row) -> new OrderBuyer(rs.getObject("buyer_id", UUID.class), rs.getString("email")),
                orderId).stream().findFirst();
    }

    public List<ReviewSummary> reviews(String status, String query, int limit, int offset) {
        String term = like(query);
        return jdbc.query("""
                select r.id,r.buyer_id,u.display_name buyer_name,r.product_id,p.name product_name,
                       r.shop_id,s.name shop_name,r.rating,r.title,r.body,r.media_keys::text,r.seller_reply,
                       r.status,ma.reason moderation_reason,
                       r.created_at,r.updated_at
                from product_reviews r join users u on u.id=r.buyer_id
                join products p on p.id=r.product_id join shops s on s.id=r.shop_id
                left join lateral (select reason from moderation_actions where target_review_id=r.id
                                   order by created_at desc limit 1) ma on true
                where (cast(? as text) is null or r.status=?)
                  and (cast(? as text) is null or lower(coalesce(r.title,'')) like ? escape '\\'
                       or lower(coalesce(r.body,'')) like ? escape '\\'
                       or lower(p.name) like ? escape '\\')
                order by r.created_at desc,r.id desc limit ? offset ?
                """, this::mapReview, status, status, term, term, term, term, limit, offset);
    }

    public Optional<ReviewState> lockReview(UUID id) {
        return jdbc.query("select id,buyer_id,shop_id,status from product_reviews where id=? for update",
                (rs, row) -> new ReviewState(rs.getObject("id", UUID.class), rs.getObject("buyer_id", UUID.class),
                        rs.getObject("shop_id", UUID.class), rs.getString("status")), id).stream().findFirst();
    }
    public boolean updateReviewStatus(UUID id, String from, String to) {
        return jdbc.update("update product_reviews set status=? where id=? and status=?", to, id, from) == 1;
    }
    public Optional<ReviewSummary> review(UUID id) {
        return jdbc.query("""
                select r.id,r.buyer_id,u.display_name buyer_name,r.product_id,p.name product_name,
                       r.shop_id,s.name shop_name,r.rating,r.title,r.body,r.media_keys::text,r.seller_reply,
                       r.status,ma.reason moderation_reason,
                       r.created_at,r.updated_at
                from product_reviews r join users u on u.id=r.buyer_id join products p on p.id=r.product_id
                join shops s on s.id=r.shop_id
                left join lateral (select reason from moderation_actions where target_review_id=r.id
                                   order by created_at desc limit 1) ma on true where r.id=?
                """, this::mapReview, id).stream().findFirst();
    }

    private UserDetail mapUserDetail(ResultSet rs, int row) throws SQLException {
        return new UserDetail(rs.getObject("id", UUID.class), rs.getString("email"), rs.getString("phone"),
                rs.getString("display_name"), rs.getString("status"), rs.getString("status_reason"),
                rs.getObject("status_changed_by", UUID.class), nullableInstant(rs, "status_changed_at"),
                rs.getLong("version"), list(rs.getString("roles")), nullableInstant(rs, "email_verified_at"),
                nullableInstant(rs, "phone_verified_at"), nullableInstant(rs, "last_login_at"),
                instant(rs, "created_at"));
    }
    private RoleResponse mapRole(ResultSet rs, int row) throws SQLException {
        return new RoleResponse(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"),
                rs.getString("description"), rs.getBoolean("is_system"), rs.getBoolean("is_active"),
                rs.getLong("version"), list(rs.getString("permissions")));
    }
    private ReviewSummary mapReview(ResultSet rs, int row) throws SQLException {
        return new ReviewSummary(rs.getObject("id", UUID.class), rs.getObject("buyer_id", UUID.class),
                rs.getString("buyer_name"), rs.getObject("product_id", UUID.class), rs.getString("product_name"),
                rs.getObject("shop_id", UUID.class), rs.getString("shop_name"), rs.getInt("rating"),
                rs.getString("title"), rs.getString("body"), strings(rs.getString("media_keys")),
                rs.getString("seller_reply"), rs.getString("status"),
                rs.getString("moderation_reason"), instant(rs, "created_at"), instant(rs, "updated_at"));
    }
    private List<String> strings(String value) {
        try { return mapper.readValue(value, new TypeReference<>() { }); }
        catch (JacksonException ex) { throw new IllegalStateException("Invalid review media JSON", ex); }
    }
    private static String like(String value) {
        if (value == null || value.isBlank()) return null;
        String escaped = value.strip().toLowerCase(Locale.ROOT).replace("\\", "\\\\")
                .replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }
    private static List<String> list(String value) {
        return value == null || value.isBlank() ? List.of() : List.of(value.split(","));
    }
    private static String nullable(String value) { return value == null || value.isBlank() ? null : value.strip(); }
    private static Instant instant(ResultSet rs, String name) throws SQLException { return rs.getTimestamp(name).toInstant(); }
    private static Instant nullableInstant(ResultSet rs, String name) throws SQLException {
        Timestamp value = rs.getTimestamp(name); return value == null ? null : value.toInstant();
    }

    public record UserState(UUID id, String status, long version) { }
    public record RoleState(UUID id, String code, boolean system, boolean active, long version) { }
    public record ReviewState(UUID id, UUID buyerId, UUID shopId, String status) { }
    public record OrderBuyer(UUID buyerId, String buyerEmail) { }
}
