package com.fashioncommerce.fashioncommercebackend.shop.repository;

import com.fashioncommerce.fashioncommercebackend.common.asset.AssetUrlResolver;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.fashioncommerce.fashioncommercebackend.shop.dto.ShopDtos.*;
import com.fashioncommerce.fashioncommercebackend.shop.dto.ShopDtos;
import com.fashioncommerce.fashioncommercebackend.seller.dto.SellerOnboardingDtos.ShippingProviderResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;

@Repository
public class ShopRepository {
    private static final String SHOP_COLUMNS = """
            s.id, s.owner_user_id, s.application_id, s.name, s.slug, s.description,
            s.logo_key, s.banner_key, s.contact_email, s.contact_phone, s.pickup_address,
            s.status, s.activated_at, s.suspended_at, s.created_at, s.updated_at
            """;
    private static final String SHOP_SUMMARY_COLUMNS = """
            s.id, s.owner_user_id, s.name, s.slug, s.logo_key, s.status,
            s.activated_at, s.suspended_at, s.created_at, s.updated_at
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final AssetUrlResolver assetUrls;

    public ShopRepository(JdbcTemplate jdbc, ObjectMapper objectMapper, AssetUrlResolver assetUrls) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.assetUrls = assetUrls;
    }

    public Optional<ShopResponse> find(UUID shopId) {
        return jdbc.query("select " + SHOP_COLUMNS + " from shops s where s.id = ?", this::mapShop, shopId)
                .stream().findFirst();
    }

    public Optional<ShopResponse> findForUpdate(UUID shopId) {
        return jdbc.query("select " + SHOP_COLUMNS + " from shops s where s.id = ? for update", this::mapShop, shopId)
                .stream().findFirst();
    }

    public List<MyShopSummaryResponse> findForUser(UUID userId, int limitPlusOne, int offset) {
        return jdbc.query("""
                select s.id,s.owner_user_id,s.name,s.slug,s.logo_key,s.status,
                       s.activated_at,s.suspended_at,s.created_at,s.updated_at,
                       coalesce(array_agg(distinct r.code order by r.code)
                           filter (where r.code is not null),array[]::varchar[]) my_roles,
                       coalesce(array_agg(distinct p.code order by p.code)
                           filter (where p.code is not null and f.id is not null),array[]::varchar[]) my_permissions
                from shops s
                join shop_members sm on sm.shop_id=s.id and sm.user_id=? and sm.status='ACTIVE'
                left join shop_member_roles smr on smr.member_id=sm.id
                left join roles r on r.id=smr.role_id and r.scope=smr.scope and r.scope='SHOP' and r.is_active
                left join role_permissions rp on rp.role_id=r.id and rp.scope=r.scope
                left join permissions p on p.id=rp.permission_id and p.scope=rp.scope
                left join features f on f.id=p.feature_id and f.scope=p.scope and f.is_active
                group by s.id,s.owner_user_id,s.name,s.slug,s.logo_key,s.status,
                         s.activated_at,s.suspended_at,s.created_at,s.updated_at
                order by s.created_at desc limit ? offset ?
                """, this::mapMyShopSummary, userId, limitPlusOne, offset);
    }

    public Optional<PublicShopResponse> findPublic(String shopRef) {
        return jdbc.query("""
                select s.id,s.name,s.slug,s.description,s.logo_key,s.banner_key,
                       coalesce(s.activated_at,s.created_at) joined_at,
                       coalesce(products.product_count,0) product_count,
                       coalesce(products.sale_product_count,0) sale_product_count,
                       coalesce(sales.sold_count,0) sold_count,
                       coalesce(reviews.review_count,0) review_count,
                       coalesce(reviews.average_rating,0) average_rating
                from shops s
                left join lateral (
                    select count(*) product_count,
                           count(*) filter (where exists (
                               select 1 from product_variants v
                               where v.product_id=pr.id and v.status='ACTIVE'
                                 and v.compare_at_price_minor>v.price_minor)) sale_product_count
                    from products pr where pr.shop_id=s.id and pr.status='ACTIVE'
                      and exists(select 1 from product_variants av
                          join inventory_balances ib on ib.variant_id=av.id
                          where av.product_id=pr.id and av.status='ACTIVE')
                ) products on true
                left join lateral (
                    select coalesce(sum(oi.quantity),0) sold_count
                    from order_items oi join shop_orders so on so.id=oi.shop_order_id
                    where oi.shop_id=s.id and so.status in ('DELIVERED','COMPLETED')
                ) sales on true
                left join lateral (
                    select count(*) review_count,avg(rating) average_rating
                    from product_reviews r where r.shop_id=s.id and r.status='PUBLISHED'
                ) reviews on true
                where s.status='ACTIVE' and (s.slug=? or s.id::text=?)
                """, this::mapPublicShop, shopRef, shopRef).stream().findFirst();
    }

    public List<ShopSummaryResponse> findAll(String status, int limitPlusOne, int offset) {
        if (status == null) {
            return jdbc.query("select " + SHOP_SUMMARY_COLUMNS + " from shops s order by s.created_at desc limit ? offset ?",
                    this::mapShopSummary, limitPlusOne, offset);
        }
        return jdbc.query("select " + SHOP_SUMMARY_COLUMNS + " from shops s where s.status = ? " +
                        "order by s.created_at desc limit ? offset ?", this::mapShopSummary, status, limitPlusOne, offset);
    }

    public void update(UUID shopId, UpdateRequest request) {
        List<String> assignments = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        Map<String, String> columns = Map.of("name", "name", "slug", "slug", "description", "description",
                "logoKey", "logo_key", "bannerKey", "banner_key", "contactEmail", "contact_email",
                "contactPhone", "contact_phone", "pickupAddress", "pickup_address");
        for (String field : columns.keySet()) {
            if (!request.supplied(field)) continue;
            Object value = switch (field) {
                case "name" -> strip(request.name());
                case "slug" -> lower(request.slug());
                case "description" -> strip(request.description());
                case "logoKey" -> strip(request.logoKey());
                case "bannerKey" -> strip(request.bannerKey());
                case "contactEmail" -> lower(request.contactEmail());
                case "contactPhone" -> strip(request.contactPhone());
                case "pickupAddress" -> json(request.pickupAddress().asMap());
                default -> throw new IllegalArgumentException("Unknown shop field");
            };
            assignments.add(columns.get(field) + (field.equals("pickupAddress") ? "=?::jsonb" : "=?"));
            args.add(value);
        }
        args.add(shopId);
        jdbc.update("update shops set " + String.join(",", assignments) + " where id=?", args.toArray());
        if (request.pickupAddress() != null) {
            PickupAddress address = request.pickupAddress();
            // The dispatch origin and the editable shop profile must refer to the same address.
            jdbc.update("""
                    update shop_pickup_addresses set contact_name=?,contact_phone=?,province_code=?,province_name=?,
                        ward_code=null,ward_name=?,address_detail=?
                    where shop_id=? and is_active and (is_default_pickup or id in
                        (select pickup_address_id from shop_shipping_configs where shop_id=? and is_enabled))
                    """, address.contactName().strip(), address.contactPhone().strip(), address.provinceCode(),
                    address.province().strip(), address.ward(), address.addressLine1().strip(), shopId, shopId);
        }
    }

    public SettingsResponse settings(UUID shopId) {
        return jdbc.query("""
                select shop_id, handling_days, return_window_days, default_shipping_fee_minor,
                       allow_cod, auto_accept_orders from shop_settings where shop_id = ?
                """, (rs, row) -> new SettingsResponse(
                rs.getObject("shop_id", UUID.class), rs.getShort("handling_days"),
                rs.getShort("return_window_days"), rs.getLong("default_shipping_fee_minor"),
                rs.getBoolean("allow_cod"), rs.getBoolean("auto_accept_orders")), shopId).stream().findFirst().orElseThrow();
    }

    public List<ShippingProviderResponse> shippingProviders(UUID shopId) {
        return jdbc.query("""
                select p.code,p.name,p.description,p.is_active,c.is_enabled,c.pickup_address_id
                from shop_shipping_configs c join shipping_providers p on p.id=c.provider_id
                join shop_pickup_addresses a on a.id=c.pickup_address_id and a.shop_id=c.shop_id
                where c.shop_id=? and a.is_active order by p.name
                """, (rs, row) -> new ShippingProviderResponse(rs.getString("code"), rs.getString("name"),
                rs.getString("description"), rs.getBoolean("is_active"), rs.getBoolean("is_enabled"),
                rs.getObject("pickup_address_id", UUID.class)), shopId);
    }

    public void updateSettings(UUID shopId, UpdateSettingsRequest request) {
        jdbc.update("""
                update shop_settings set handling_days = ?, return_window_days = ?,
                    default_shipping_fee_minor = ?, allow_cod = ?, auto_accept_orders = ?
                where shop_id = ?
                """, request.handlingDays(), request.returnWindowDays(), request.defaultShippingFeeMinor(),
                request.allowCod(), request.autoAcceptOrders(), shopId);
    }

    public Optional<UserRow> activeUserByEmail(String email) {
        return jdbc.query("select id, email, display_name from users where lower(email) = lower(?) and status = 'ACTIVE'",
                (rs, row) -> new UserRow(rs.getObject("id", UUID.class), rs.getString("email"),
                        rs.getString("display_name")), email).stream().findFirst();
    }

    public Optional<MemberRow> memberForUpdate(UUID shopId, UUID userId) {
        return jdbc.query("""
                select id, shop_id, user_id, invited_by, status, joined_at, created_at
                from shop_members where shop_id = ? and user_id = ? for update
                """, this::mapMemberRow, shopId, userId).stream().findFirst();
    }

    public Optional<MemberRow> memberByIdForUpdate(UUID shopId, UUID memberId) {
        return jdbc.query("""
                select id, shop_id, user_id, invited_by, status, joined_at, created_at
                from shop_members where shop_id = ? and id = ? for update
                """, this::mapMemberRow, shopId, memberId).stream().findFirst();
    }

    public UUID createInvitation(UUID shopId, UUID userId, UUID invitedBy) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into shop_members (id, shop_id, user_id, invited_by, status)
                values (?, ?, ?, ?, 'INVITED')
                """, id, shopId, userId, invitedBy);
        return id;
    }

    public UUID createActiveMember(UUID shopId, UUID userId, UUID invitedBy) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into shop_members (id, shop_id, user_id, invited_by, status, joined_at)
                values (?, ?, ?, ?, 'ACTIVE', now())
                """, id, shopId, userId, invitedBy);
        return id;
    }

    public Optional<MemberRow> invitationForUpdate(UUID memberId, UUID userId) {
        return jdbc.query("""
                select id, shop_id, user_id, invited_by, status, joined_at, created_at
                from shop_members where id = ? and user_id = ? for update
                """, this::mapMemberRow, memberId, userId).stream().findFirst();
    }

    public Optional<MemberRow> invitation(UUID memberId, UUID userId) {
        return jdbc.query("""
                select id, shop_id, user_id, invited_by, status, joined_at, created_at
                from shop_members where id = ? and user_id = ?
                """, this::mapMemberRow, memberId, userId).stream().findFirst();
    }

    public void reinvite(UUID memberId, UUID invitedBy) {
        jdbc.update("""
                update shop_members set status = 'INVITED', invited_by = ?, joined_at = null
                where id = ?
                """, invitedBy, memberId);
    }

    public boolean acceptInvitation(UUID memberId, UUID userId) {
        return jdbc.update("""
                update shop_members set status = 'ACTIVE', joined_at = now()
                where id = ? and user_id = ? and status = 'INVITED'
                """, memberId, userId) == 1;
    }

    public boolean declineInvitation(UUID memberId, UUID userId) {
        return jdbc.update("""
                update shop_members set status = 'DECLINED'
                where id = ? and user_id = ? and status = 'INVITED'
                """, memberId, userId) == 1;
    }

    public void disableMember(UUID memberId) {
        jdbc.update("update shop_members set status = 'DISABLED' where id = ?", memberId);
    }

    public List<MemberResponse> members(UUID shopId, int limitPlusOne, int offset) {
        return jdbc.query("""
                select sm.id, sm.user_id, u.email, u.display_name, sm.status, sm.invited_by,
                       sm.joined_at, sm.created_at,
                       coalesce(array_agg(r.code order by r.code) filter (where r.code is not null),
                                array[]::varchar[]) roles
                from shop_members sm join users u on u.id = sm.user_id
                left join shop_member_roles smr on smr.member_id=sm.id
                left join roles r on r.id=smr.role_id and r.scope='SHOP'
                where sm.shop_id = ?
                group by sm.id,sm.user_id,u.email,u.display_name,sm.status,sm.invited_by,sm.joined_at,sm.created_at
                order by sm.created_at limit ? offset ?
                """, this::mapMemberResponse, shopId, limitPlusOne, offset);
    }

    public Optional<MemberResponse> member(UUID shopId, UUID memberId) {
        return jdbc.query("""
                select sm.id, sm.user_id, u.email, u.display_name, sm.status, sm.invited_by,
                       sm.joined_at, sm.created_at,
                       coalesce(array_agg(r.code order by r.code) filter (where r.code is not null),
                                array[]::varchar[]) roles
                from shop_members sm join users u on u.id = sm.user_id
                left join shop_member_roles smr on smr.member_id=sm.id
                left join roles r on r.id=smr.role_id and r.scope='SHOP'
                where sm.shop_id = ? and sm.id = ?
                group by sm.id,sm.user_id,u.email,u.display_name,sm.status,sm.invited_by,sm.joined_at,sm.created_at
                """, this::mapMemberResponse, shopId, memberId).stream().findFirst();
    }

    public List<InvitationResponse> invitations(UUID userId) {
        return jdbc.query("""
                select sm.id, sm.shop_id, s.name, sm.invited_by, sm.created_at,
                       coalesce(array_agg(r.code order by r.code) filter (where r.code is not null),
                                array[]::varchar[]) roles
                from shop_members sm join shops s on s.id = sm.shop_id
                left join shop_member_roles smr on smr.member_id=sm.id
                left join roles r on r.id=smr.role_id and r.scope='SHOP'
                where sm.user_id = ? and sm.status = 'INVITED' and s.status = 'ACTIVE'
                group by sm.id,sm.shop_id,s.name,sm.invited_by,sm.created_at
                order by sm.created_at desc
                """, (rs, row) -> {
            UUID memberId = rs.getObject("id", UUID.class);
            return new InvitationResponse(memberId, rs.getObject("shop_id", UUID.class), rs.getString("name"),
                    rs.getObject("invited_by", UUID.class), instant(rs, "created_at"), stringArray(rs, "roles"));
        }, userId);
    }

    public Map<String, UUID> shopRoles() {
        Map<String, UUID> roles = new HashMap<>();
        jdbc.query("select id, code from roles where scope = 'SHOP' and is_active",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> roles.put(rs.getString("code"), rs.getObject("id", UUID.class)));
        return roles;
    }

    public List<RoleResponse> assignableShopRoles() {
        return jdbc.query("""
                select code, name, description from roles
                where scope = 'SHOP' and code = 'SHOP_STAFF' and is_active order by code
                """, (rs, row) -> new RoleResponse(rs.getString("code"), rs.getString("name"),
                rs.getString("description")));
    }

    public void replaceRoles(UUID memberId, Collection<UUID> roleIds, UUID grantedBy) {
        jdbc.update("delete from shop_member_roles where member_id = ?", memberId);
        jdbc.batchUpdate("""
                insert into shop_member_roles (member_id, role_id, scope, granted_by)
                values (?, ?, 'SHOP', ?)
                """, roleIds.stream().map(roleId -> new Object[]{memberId, roleId, grantedBy}).toList());
    }

    public void addRole(UUID memberId, UUID roleId, UUID grantedBy) {
        jdbc.update("""
                insert into shop_member_roles (member_id, role_id, scope, granted_by)
                values (?, ?, 'SHOP', ?) on conflict do nothing
                """, memberId, roleId, grantedBy);
    }

    public void removeRole(UUID memberId, UUID roleId) {
        jdbc.update("delete from shop_member_roles where member_id = ? and role_id = ?", memberId, roleId);
    }

    public void transferOwner(UUID shopId, UUID newOwnerId, UUID newOwnerApplicationId) {
        jdbc.update("update shops set owner_user_id = ?, application_id = ? where id = ?",
                newOwnerId, newOwnerApplicationId, shopId);
    }

    public OwnershipTransferResponse createOwnershipTransfer(UUID shopId, UUID fromOwnerId, UUID toUserId,
                                                              boolean keepPreviousOwnerAsStaff) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into shop_ownership_transfers
                    (id, shop_id, from_owner_user_id, to_user_id, keep_previous_owner_as_staff, expires_at)
                values (?, ?, ?, ?, ?, now() + interval '7 days')
                """, id, shopId, fromOwnerId, toUserId, keepPreviousOwnerAsStaff);
        return ownershipTransfer(id).orElseThrow();
    }

    public void expirePendingOwnershipTransfers(UUID shopId) {
        jdbc.update("""
                update shop_ownership_transfers set status = 'EXPIRED', decided_at = now()
                where shop_id = ? and status = 'PENDING' and expires_at <= now()
                """, shopId);
    }

    public Optional<OwnershipTransferResponse> ownershipTransfer(UUID transferId) {
        return jdbc.query("""
                select t.id, t.shop_id, s.name as shop_name, t.from_owner_user_id, t.to_user_id,
                       t.keep_previous_owner_as_staff, t.status, t.expires_at, t.decided_at, t.created_at
                from shop_ownership_transfers t join shops s on s.id = t.shop_id where t.id = ?
                """, this::mapTransfer, transferId).stream().findFirst();
    }

    public Optional<OwnershipTransferResponse> ownershipTransferForUpdate(UUID transferId) {
        return jdbc.query("""
                select t.id, t.shop_id, s.name as shop_name, t.from_owner_user_id, t.to_user_id,
                       t.keep_previous_owner_as_staff, t.status, t.expires_at, t.decided_at, t.created_at
                from shop_ownership_transfers t join shops s on s.id = t.shop_id where t.id = ? for update of t
                """, this::mapTransfer, transferId).stream().findFirst();
    }

    public List<OwnershipTransferResponse> ownershipTransfersForTarget(UUID userId) {
        return jdbc.query("""
                select t.id, t.shop_id, s.name as shop_name, t.from_owner_user_id, t.to_user_id,
                       t.keep_previous_owner_as_staff, t.status, t.expires_at, t.decided_at, t.created_at
                from shop_ownership_transfers t join shops s on s.id = t.shop_id
                where t.to_user_id = ? and t.status = 'PENDING' and t.expires_at > now()
                order by t.created_at desc
                """, this::mapTransfer, userId);
    }

    public List<OwnershipTransferResponse> ownershipTransfersForShop(UUID shopId) {
        return jdbc.query("""
                select t.id, t.shop_id, s.name as shop_name, t.from_owner_user_id, t.to_user_id,
                       t.keep_previous_owner_as_staff, t.status, t.expires_at, t.decided_at, t.created_at
                from shop_ownership_transfers t join shops s on s.id = t.shop_id
                where t.shop_id = ? order by t.created_at desc
                """, this::mapTransfer, shopId);
    }

    public boolean decideOwnershipTransfer(UUID transferId, String status) {
        return jdbc.update("""
                update shop_ownership_transfers set status = ?, decided_at = now()
                where id = ? and status = 'PENDING' and expires_at > now()
                """, status, transferId) == 1;
    }

    public boolean ownsShop(UUID userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from shops where owner_user_id = ?)",
                Boolean.class, userId));
    }

    public boolean moderate(UUID shopId, String action) {
        return switch (action) {
            case "SUSPEND" -> jdbc.update("""
                    update shops set status = 'SUSPENDED', suspended_at = now()
                    where id = ? and status = 'ACTIVE'
                    """, shopId) == 1;
            case "REACTIVATE" -> jdbc.update("""
                    update shops set status = 'ACTIVE', suspended_at = null
                    where id = ? and status = 'SUSPENDED'
                    """, shopId) == 1;
            case "CLOSE" -> close(shopId);
            default -> false;
        };
    }

    /**
     * ACTIVE / SUSPENDED / DRAFT -> CLOSED. A DRAFT shop belongs to an unfinished seller onboarding:
     * that onboarding is cancelled in the same transaction so it can no longer be submitted or approved
     * (approval would otherwise mark the seller approved while the shop stays closed).
     */
    private boolean close(UUID shopId) {
        int closed = jdbc.update("""
                update shops set status = 'CLOSED'
                where id = ? and status in ('ACTIVE', 'SUSPENDED', 'DRAFT')
                """, shopId);
        if (closed != 1) return false;
        jdbc.update("""
                update seller_onboardings set status = 'CANCELLED'
                where shop_id = ? and status in ('DRAFT', 'PENDING_REVIEW', 'REJECTED')
                """, shopId);
        return true;
    }

    private MemberResponse mapMemberResponse(ResultSet rs, int row) throws SQLException {
        UUID memberId = rs.getObject("id", UUID.class);
        return new MemberResponse(memberId, rs.getObject("user_id", UUID.class), rs.getString("email"),
                rs.getString("display_name"), rs.getString("status"), rs.getObject("invited_by", UUID.class),
                instant(rs, "joined_at"), instant(rs, "created_at"), stringArray(rs, "roles"));
    }

    private List<String> stringArray(ResultSet rs, String column) throws SQLException {
        Object raw = rs.getArray(column).getArray();
        if (raw instanceof String[] values) return List.of(values);
        Object[] values = (Object[]) raw;
        return Arrays.stream(values).map(Object::toString).toList();
    }

    private ShopResponse mapShop(ResultSet rs, int row) throws SQLException {
        String logoKey = rs.getString("logo_key");
        String bannerKey = rs.getString("banner_key");
        return new ShopResponse(rs.getObject("id", UUID.class), rs.getObject("owner_user_id", UUID.class),
                rs.getObject("application_id", UUID.class), rs.getString("name"), rs.getString("slug"),
                rs.getString("description"), logoKey, assetUrls.publicUrl(logoKey),
                bannerKey, assetUrls.publicUrl(bannerKey),
                rs.getString("contact_email"), rs.getString("contact_phone"), ShopDtos.canonicalPickupAddress(parseJson(rs.getString("pickup_address"))),
                rs.getString("status"), instant(rs, "activated_at"), instant(rs, "suspended_at"),
                instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private ShopSummaryResponse mapShopSummary(ResultSet rs, int row) throws SQLException {
        String logoKey = rs.getString("logo_key");
        return new ShopSummaryResponse(rs.getObject("id", UUID.class), rs.getObject("owner_user_id", UUID.class),
                rs.getString("name"), rs.getString("slug"), logoKey, assetUrls.publicUrl(logoKey),
                rs.getString("status"),
                instant(rs, "activated_at"), instant(rs, "suspended_at"),
                instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private MyShopSummaryResponse mapMyShopSummary(ResultSet rs, int row) throws SQLException {
        String logoKey = rs.getString("logo_key");
        return new MyShopSummaryResponse(rs.getObject("id", UUID.class), rs.getObject("owner_user_id", UUID.class),
                rs.getString("name"), rs.getString("slug"), logoKey, assetUrls.publicUrl(logoKey),
                rs.getString("status"), instant(rs, "activated_at"), instant(rs, "suspended_at"),
                instant(rs, "created_at"), instant(rs, "updated_at"),
                stringArray(rs, "my_roles"), stringArray(rs, "my_permissions"));
    }

    private PublicShopResponse mapPublicShop(ResultSet rs, int row) throws SQLException {
        String logoKey = rs.getString("logo_key");
        String bannerKey = rs.getString("banner_key");
        return new PublicShopResponse(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("slug"),
                rs.getString("description"), logoKey, assetUrls.publicUrl(logoKey), bannerKey,
                assetUrls.publicUrl(bannerKey), instant(rs, "joined_at"), rs.getLong("product_count"),
                rs.getLong("sale_product_count"), rs.getLong("sold_count"), rs.getLong("review_count"),
                rs.getDouble("average_rating"));
    }

    private MemberRow mapMemberRow(ResultSet rs, int row) throws SQLException {
        return new MemberRow(rs.getObject("id", UUID.class), rs.getObject("shop_id", UUID.class),
                rs.getObject("user_id", UUID.class), rs.getObject("invited_by", UUID.class), rs.getString("status"),
                instant(rs, "joined_at"), instant(rs, "created_at"));
    }

    private OwnershipTransferResponse mapTransfer(ResultSet rs, int row) throws SQLException {
        return new OwnershipTransferResponse(rs.getObject("id", UUID.class), rs.getObject("shop_id", UUID.class),
                rs.getString("shop_name"), rs.getObject("from_owner_user_id", UUID.class),
                rs.getObject("to_user_id", UUID.class), rs.getBoolean("keep_previous_owner_as_staff"),
                rs.getString("status"), instant(rs, "expires_at"), instant(rs, "decided_at"),
                instant(rs, "created_at"));
    }

    private Map<String, Object> parseJson(String value) {
        try {
            return objectMapper.readValue(value, new TypeReference<>() { });
        }
        catch (JacksonException ex) {
            throw new IllegalStateException("Invalid pickup address JSON in database", ex);
        }
    }

    private String json(Map<String, ?> value) {
        try {
            return objectMapper.writeValueAsString(value);
        }
        catch (JacksonException ex) {
            throw new IllegalArgumentException("Pickup address is not serializable", ex);
        }
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static String strip(String value) {
        return value == null ? null : value.strip();
    }

    private static String lower(String value) {
        return value == null ? null : value.strip().toLowerCase(Locale.ROOT);
    }

    public record UserRow(UUID id, String email, String displayName) { }
    public record MemberRow(UUID id, UUID shopId, UUID userId, UUID invitedBy, String status,
                            Instant joinedAt, Instant createdAt) { }
}
