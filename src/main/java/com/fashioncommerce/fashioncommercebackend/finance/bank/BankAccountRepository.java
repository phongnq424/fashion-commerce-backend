package com.fashioncommerce.fashioncommercebackend.finance.bank;

import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankAccountResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class BankAccountRepository {
    private static final String SELECT = """
            select b.id,b.owner_type,b.shop_id,b.user_id,b.bank_code,b.account_number,b.account_holder,b.status,
                   b.review_note,b.reviewed_at,b.version,b.updated_at,
                   coalesce(s.name,u.display_name) owner_name
            from bank_accounts b
            left join shops s on s.id=b.shop_id
            left join users u on u.id=b.user_id
            """;

    private final JdbcTemplate jdbc;

    public BankAccountRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public Optional<BankAccountResponse> forShop(UUID shopId) {
        return jdbc.query(SELECT + " where b.owner_type='SHOP' and b.shop_id=?", this::map, shopId).stream().findFirst();
    }

    public Optional<BankAccountResponse> forUser(UUID userId) {
        return jdbc.query(SELECT + " where b.owner_type='USER' and b.user_id=?", this::map, userId).stream().findFirst();
    }

    public Optional<BankAccountResponse> byId(UUID id) {
        return jdbc.query(SELECT + " where b.id=?", this::map, id).stream().findFirst();
    }

    /** Khoá dòng để duyệt; trả về null nếu không có. */
    public Optional<BankAccountResponse> lock(UUID id) {
        List<UUID> ids = jdbc.queryForList("select id from bank_accounts where id=? for update", UUID.class, id);
        return ids.isEmpty() ? Optional.empty() : byId(id);
    }

    /** Tạo mới hoặc thay thông tin; mọi thay đổi đưa tài khoản về PENDING để tài chính nền tảng xác minh lại. */
    public void saveForShop(UUID shopId, String bankCode, String number, String holder, UUID actor) {
        jdbc.update("""
                insert into bank_accounts(owner_type,shop_id,bank_code,account_number,account_holder,updated_by)
                values('SHOP',?,?,?,?,?)
                on conflict (shop_id) where owner_type='SHOP' do update set
                    bank_code=excluded.bank_code,account_number=excluded.account_number,
                    account_holder=excluded.account_holder,updated_by=excluded.updated_by,status='PENDING',
                    review_note=null,reviewed_by=null,reviewed_at=null,version=bank_accounts.version+1
                """, shopId, bankCode, number, holder, actor);
    }

    public void saveForUser(UUID userId, String bankCode, String number, String holder) {
        jdbc.update("""
                insert into bank_accounts(owner_type,user_id,bank_code,account_number,account_holder,updated_by)
                values('USER',?,?,?,?,?)
                on conflict (user_id) where owner_type='USER' do update set
                    bank_code=excluded.bank_code,account_number=excluded.account_number,
                    account_holder=excluded.account_holder,updated_by=excluded.updated_by,status='PENDING',
                    review_note=null,reviewed_by=null,reviewed_at=null,version=bank_accounts.version+1
                """, userId, bankCode, number, holder, userId);
    }

    public boolean decide(UUID id, long expectedVersion, String status, UUID actor, String note, Instant at) {
        return jdbc.update("""
                update bank_accounts set status=?,reviewed_by=?,reviewed_at=?,review_note=?,version=version+1
                where id=? and version=? and status='PENDING'
                """, status, actor, Timestamp.from(at), note, id, expectedVersion) == 1;
    }

    public List<BankAccountResponse> list(String status, int limit, int offset) {
        List<Object> args = new ArrayList<>();
        String where = "";
        if (status != null) { where = " where b.status=?"; args.add(status); }
        args.add(limit); args.add(offset);
        // Chờ xác minh: cũ nhất trước (xử lý theo thứ tự); còn lại: mới nhất trước.
        String order = "PENDING".equals(status) ? " order by b.updated_at,b.id" : " order by b.updated_at desc,b.id desc";
        return jdbc.query(SELECT + where + order + " limit ? offset ?", this::map, args.toArray());
    }

    /**
     * Tên được phép làm chủ tài khoản nhận doanh thu của shop: họ tên trên CCCD và tên pháp lý / tên hộ kinh doanh /
     * người đại diện trong hồ sơ thuế — chỉ lấy hồ sơ đã được duyệt khi đăng ký bán hàng.
     */
    public List<String> approvedShopNames(UUID shopId) {
        List<String> names = jdbc.queryForList("""
                select i.legal_name from seller_onboardings o
                join seller_identity_verifications i on i.onboarding_id=o.id and i.status='APPROVED'
                where o.shop_id=?
                union all
                select n from seller_onboardings o
                join seller_tax_profiles t on t.onboarding_id=o.id and t.status='APPROVED'
                cross join lateral (values (t.legal_name),(t.business_name),(t.legal_representative_name)) v(n)
                where o.shop_id=? and n is not null
                """, String.class, shopId, shopId);
        return new ArrayList<>(new LinkedHashSet<>(names));
    }

    public Optional<UUID> shopOwner(UUID shopId) {
        return jdbc.queryForList("select owner_user_id from shops where id=?", UUID.class, shopId).stream().findFirst();
    }

    public boolean shopExists(UUID shopId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from shops where id=?)",
                Boolean.class, shopId));
    }

    private BankAccountResponse map(ResultSet rs, int row) throws SQLException {
        Timestamp reviewed = rs.getTimestamp("reviewed_at");
        String code = rs.getString("bank_code");
        return new BankAccountResponse(rs.getObject("id", UUID.class), rs.getString("owner_type"),
                rs.getObject("shop_id", UUID.class), rs.getObject("user_id", UUID.class), code,
                VietnamBanks.name(code), rs.getString("account_number"), rs.getString("account_holder"),
                rs.getString("status"), rs.getString("review_note"), reviewed == null ? null : reviewed.toInstant(),
                rs.getLong("version"), rs.getTimestamp("updated_at").toInstant(), rs.getString("owner_name"), null);
    }
}
