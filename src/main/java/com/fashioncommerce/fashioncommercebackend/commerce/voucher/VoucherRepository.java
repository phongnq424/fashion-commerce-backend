package com.fashioncommerce.fashioncommercebackend.commerce.voucher;

import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.AppliedVoucherSnapshot;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.CreateVoucherRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.DiscountType;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.AppliesTo;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.UpdateVoucherRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.VoucherResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Repository
public class VoucherRepository {
    private static final String COLUMNS = """
            v.id,v.shop_id,v.code,v.name,v.description,v.applies_to,v.discount_type,
            v.discount_rate_bp,v.discount_amount_minor,v.max_discount_minor,v.min_spend_minor,
            v.usage_limit,v.used_count,v.per_user_limit,v.starts_at,v.ends_at,v.is_active,
            v.version,v.created_at,v.updated_at
            """;

    private final JdbcTemplate jdbc;

    public VoucherRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public UUID create(UUID shopId, UUID actorId, CreateVoucherRequest request) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into vouchers
                    (id,shop_id,code,name,description,scope,applies_to,discount_type,
                     discount_rate_bp,discount_amount_minor,max_discount_minor,min_spend_minor,
                     usage_limit,per_user_limit,starts_at,ends_at,is_active)
                values (?,?,?,?,?,'SHOP',?,?,?,?,?,?,?,?,?,?,?)
                """, id, shopId, normalizeCode(request.code()), request.name().strip(), nullable(request.description()),
                request.appliesTo().name(), request.discountType().name(), request.discountRateBp(),
                request.discountAmountMinor(), request.maxDiscountMinor(), request.minSpendMinor(),
                request.usageLimit(), request.perUserLimit(), timestamp(request.startsAt()),
                timestamp(request.endsAt()), request.active());
        event(id, actorId, "CREATED", null);
        return id;
    }

    public Optional<VoucherResponse> detail(UUID shopId, UUID voucherId) {
        return jdbc.query("select " + COLUMNS + " from vouchers v where v.id=? and v.shop_id=?",
                this::mapResponse, voucherId, shopId).stream().findFirst();
    }

    public List<VoucherResponse> list(UUID shopId, int limit, int offset) {
        return jdbc.query("select " + COLUMNS + " from vouchers v where v.shop_id=? "
                        + "order by v.created_at desc,v.id desc limit ? offset ?",
                this::mapResponse, shopId, limit, offset);
    }

    public boolean update(UUID shopId, UUID voucherId, UUID actorId, UpdateVoucherRequest request) {
        int changed = jdbc.update("""
                update vouchers set name=?,description=?,applies_to=?,discount_type=?,discount_rate_bp=?,
                    discount_amount_minor=?,max_discount_minor=?,min_spend_minor=?,usage_limit=?,
                    per_user_limit=?,starts_at=?,ends_at=?,version=version+1
                where id=? and shop_id=? and version=? and used_count<=?
                """, request.name().strip(), nullable(request.description()), request.appliesTo().name(),
                request.discountType().name(), request.discountRateBp(), request.discountAmountMinor(),
                request.maxDiscountMinor(), request.minSpendMinor(), request.usageLimit(), request.perUserLimit(),
                timestamp(request.startsAt()), timestamp(request.endsAt()), voucherId, shopId,
                request.expectedVersion(), request.usageLimit());
        if (changed == 1) event(voucherId, actorId, "UPDATED", null);
        return changed == 1;
    }

    public boolean changeStatus(UUID shopId, UUID voucherId, UUID actorId, long expectedVersion,
            boolean active, String note) {
        int changed = jdbc.update("""
                update vouchers set is_active=?,version=version+1
                where id=? and shop_id=? and version=? and is_active<>?
                """, active, voucherId, shopId, expectedVersion, active);
        if (changed == 1) event(voucherId, actorId, active ? "ACTIVATED" : "DEACTIVATED", note);
        return changed == 1;
    }

    public List<VoucherRow> byCodes(UUID buyerId, Collection<String> codes, boolean lock) {
        if (codes.isEmpty()) return List.of();
        String marks = String.join(",", Collections.nCopies(codes.size(), "?"));
        List<Object> args = new ArrayList<>();
        args.add(buyerId);
        args.addAll(codes.stream().map(VoucherRepository::normalizeCode).toList());
        String locking = lock ? " for update of v" : "";
        String sql = "select " + COLUMNS + ","
                + " (select count(*) from voucher_redemptions vr"
                + " where vr.voucher_id=v.id and vr.buyer_id=? and vr.status<>'RELEASED') buyer_uses"
                + " from vouchers v where v.scope='SHOP' and v.code in (" + marks + ") order by v.id" + locking;
        return jdbc.query(sql, this::mapRow, args.toArray());
    }

    public List<VoucherRow> available(UUID buyerId, UUID shopId, Instant at) {
        String sql = "select " + COLUMNS + ","
                + " (select count(*) from voucher_redemptions vr"
                + " where vr.voucher_id=v.id and vr.buyer_id=? and vr.status<>'RELEASED') buyer_uses"
                + " from vouchers v where v.shop_id=? and v.scope='SHOP' and v.is_active"
                + " and v.starts_at<=? and v.ends_at>? and v.used_count<v.usage_limit"
                + " order by v.ends_at,v.code";
        return jdbc.query(sql, this::mapRow, buyerId, shopId, timestamp(at), timestamp(at));
    }

    public void redeem(UUID buyerId, UUID orderId, java.util.Map<UUID, UUID> shopOrderIds,
            List<AppliedVoucherSnapshot> applied) {
        for (AppliedVoucherSnapshot voucher : applied) {
            UUID shopOrderId = shopOrderIds.get(voucher.shopId());
            if (shopOrderId == null) throw new IllegalStateException("Voucher shop is missing from order");
            if (jdbc.update("""
                    update vouchers set used_count=used_count+1,version=version+1
                    where id=? and used_count<usage_limit
                    """, voucher.voucherId()) != 1) {
                throw new IllegalStateException("Voucher usage limit changed while placing order");
            }
            jdbc.update("""
                    insert into voucher_redemptions
                        (id,voucher_id,buyer_id,order_id,shop_order_id,discount_minor,status,
                         applied_at,voucher_scope,shop_id)
                    values (?,?,?,?,?,?,'APPLIED',now(),'SHOP',?)
                    """, UUID.randomUUID(), voucher.voucherId(), buyerId, orderId, shopOrderId,
                    voucher.discountMinor(), voucher.shopId());
        }
    }

    private VoucherResponse mapResponse(ResultSet rs, int row) throws SQLException {
        VoucherRow value = mapRow(rs, row);
        return value.response();
    }

    private VoucherRow mapRow(ResultSet rs, int row) throws SQLException {
        return new VoucherRow(rs.getObject("id", UUID.class), rs.getObject("shop_id", UUID.class),
                rs.getString("code"), rs.getString("name"), rs.getString("description"),
                AppliesTo.valueOf(rs.getString("applies_to")),
                DiscountType.valueOf(rs.getString("discount_type")), nullableInteger(rs, "discount_rate_bp"),
                nullableLong(rs, "discount_amount_minor"), nullableLong(rs, "max_discount_minor"),
                rs.getLong("min_spend_minor"), rs.getInt("usage_limit"), rs.getInt("used_count"),
                rs.getInt("per_user_limit"), instant(rs, "starts_at"), instant(rs, "ends_at"),
                rs.getBoolean("is_active"), rs.getLong("version"), instant(rs, "created_at"),
                instant(rs, "updated_at"), hasColumn(rs, "buyer_uses") ? rs.getInt("buyer_uses") : 0);
    }

    private void event(UUID voucherId, UUID actorId, String type, String note) {
        jdbc.update("""
                insert into voucher_events (id,voucher_id,actor_user_id,event_type,note)
                values (?,?,?,?,?)
                """, UUID.randomUUID(), voucherId, actorId, type, nullable(note));
    }

    private static boolean hasColumn(ResultSet rs, String column) {
        try { rs.findColumn(column); return true; }
        catch (SQLException ignored) { return false; }
    }

    private static Integer nullableInteger(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column).toInstant();
    }

    private static Timestamp timestamp(Instant value) { return Timestamp.from(value); }
    private static String normalizeCode(String value) { return value.strip().toUpperCase(Locale.ROOT); }
    private static String nullable(String value) { return value == null || value.isBlank() ? null : value.strip(); }

    public record VoucherRow(
            UUID id, UUID shopId, String code, String name, String description,
            AppliesTo appliesTo, DiscountType discountType, Integer discountRateBp,
            Long discountAmountMinor, Long maxDiscountMinor, long minSpendMinor,
            int usageLimit, int usedCount, int perUserLimit, Instant startsAt, Instant endsAt,
            boolean active, long version, Instant createdAt, Instant updatedAt, int buyerUses) {
        VoucherResponse response() {
            return new VoucherResponse(id, shopId, code, name, description, appliesTo, discountType,
                    discountRateBp, discountAmountMinor, maxDiscountMinor, minSpendMinor, usageLimit,
                    usedCount, perUserLimit, startsAt, endsAt, active, version, createdAt, updatedAt);
        }
    }
}
