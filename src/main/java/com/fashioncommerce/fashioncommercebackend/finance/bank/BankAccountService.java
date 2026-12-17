package com.fashioncommerce.fashioncommercebackend.finance.bank;

import com.fashioncommerce.fashioncommercebackend.common.audit.AuditLogRepository;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankAccountDecisionRequest;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankAccountRequest;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankAccountResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Tài khoản ngân hàng nhận tiền.
 * <ul>
 *   <li>Shop: nhận tiền rút doanh thu. Chủ tài khoản phải trùng họ tên CCCD / tên trong hồ sơ thuế đã duyệt.</li>
 *   <li>Người mua: nhận hoàn tiền tay cho đơn COD.</li>
 * </ul>
 * Kiểm tra định dạng tại đây; tài chính nền tảng ({@code platform.finance.manage}) xác minh trước khi được dùng để chi tiền.
 */
@Service
public class BankAccountService {
    private static final Set<String> STATUSES = Set.of("PENDING", "VERIFIED", "REJECTED");
    private final BankAccountRepository accounts;
    private final AuditLogRepository audit;
    private final NotificationRepository notifications;

    public BankAccountService(BankAccountRepository accounts, AuditLogRepository audit,
                              NotificationRepository notifications) {
        this.accounts = accounts;
        this.audit = audit;
        this.notifications = notifications;
    }

    public List<VietnamBanks.Bank> banks() { return VietnamBanks.all(); }

    // ----- Shop -----

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.sales.read')")
    public BankAccountResponse shopAccount(UUID shopId) {
        requireShop(shopId);
        return accounts.forShop(shopId).orElseThrow(BankAccountService::notFound);
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.payout.request')")
    public BankAccountResponse saveShopAccount(UUID actor, UUID shopId, BankAccountRequest request) {
        requireShop(shopId);
        Normalized value = normalize(request);
        List<String> allowed = accounts.approvedShopNames(shopId).stream().map(BankAccountService::holderKey).toList();
        if (!allowed.isEmpty() && !allowed.contains(value.holder())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "BANK_ACCOUNT_HOLDER_MISMATCH",
                    "Account holder must match the approved identity or tax profile of the shop");
        }
        BankAccountResponse current = accounts.forShop(shopId).orElse(null);
        if (current != null && value.same(current)) return current;
        accounts.saveForShop(shopId, value.bankCode(), value.number(), value.holder(), actor);
        audit.record(actor, shopId, "SHOP_BANK_ACCOUNT_SAVED", "BANK_ACCOUNT", null,
                Map.of("bankCode", value.bankCode(), "accountLast4", last4(value.number())));
        return accounts.forShop(shopId).orElseThrow();
    }

    // ----- Người mua -----

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'return.request_own', #userId)")
    public BankAccountResponse myAccount(UUID userId) {
        return accounts.forUser(userId).orElseThrow(BankAccountService::notFound);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'return.request_own', #userId)")
    public BankAccountResponse saveMyAccount(UUID userId, BankAccountRequest request) {
        Normalized value = normalize(request);
        BankAccountResponse current = accounts.forUser(userId).orElse(null);
        if (current != null && value.same(current)) return current;
        accounts.saveForUser(userId, value.bankCode(), value.number(), value.holder());
        return accounts.forUser(userId).orElseThrow();
    }

    // ----- Tài chính nền tảng -----

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.finance.manage')")
    public SliceResponse<BankAccountResponse> adminList(String status, int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) throw new ApiException(HttpStatus.BAD_REQUEST,
                "PAGINATION_INVALID", "Limit must be 1-100 and offset must be non-negative");
        String normalized = status == null || status.isBlank() ? null : status.strip().toUpperCase(Locale.ROOT);
        if (normalized != null && !STATUSES.contains(normalized)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BANK_ACCOUNT_STATUS_INVALID", "Unknown status");
        }
        List<BankAccountResponse> rows = accounts.list(normalized, limit + 1, offset).stream()
                .map(this::withReviewContext).toList();
        boolean more = rows.size() > limit;
        return new SliceResponse<>(more ? rows.subList(0, limit) : rows, limit, offset, more);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.finance.manage')")
    public BankAccountResponse verify(UUID actor, UUID id, BankAccountDecisionRequest request) {
        return decide(actor, id, request, "VERIFIED");
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.finance.manage')")
    public BankAccountResponse reject(UUID actor, UUID id, BankAccountDecisionRequest request) {
        if (request.note() == null || request.note().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BANK_ACCOUNT_REJECT_NOTE_REQUIRED",
                    "A reason is required to reject a bank account");
        }
        return decide(actor, id, request, "REJECTED");
    }

    private BankAccountResponse decide(UUID actor, UUID id, BankAccountDecisionRequest request, String target) {
        BankAccountResponse current = accounts.lock(id).orElseThrow(BankAccountService::notFound);
        if (target.equals(current.status()) && current.version() == request.expectedVersion() + 1) {
            return withReviewContext(current); // lặp lại cùng quyết định
        }
        if (current.version() != request.expectedVersion()) {
            throw new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT",
                    "Bank account changed since it was loaded; reload and review again");
        }
        if (!"PENDING".equals(current.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "BANK_ACCOUNT_NOT_PENDING", "Bank account was already reviewed");
        }
        String note = request.note() == null || request.note().isBlank() ? null : request.note().strip();
        if (!accounts.decide(id, request.expectedVersion(), target, actor, note, Instant.now())) {
            throw new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "Bank account changed concurrently");
        }
        BankAccountResponse saved = accounts.byId(id).orElseThrow();
        boolean shop = "SHOP".equals(saved.ownerType());
        audit.record(actor, saved.shopId(), "BANK_ACCOUNT_" + target, "BANK_ACCOUNT", id,
                Map.of("ownerType", saved.ownerType(), "status", target));
        UUID recipient = shop ? accounts.shopOwner(saved.shopId()).orElse(null) : saved.userId();
        if (recipient != null) {
            boolean ok = "VERIFIED".equals(target);
            notifications.create(recipient, "BANK_ACCOUNT_" + target,
                    ok ? "Tài khoản ngân hàng đã được xác minh" : "Tài khoản ngân hàng bị từ chối",
                    ok ? (shop ? "Shop có thể tạo yêu cầu rút tiền về tài khoản này."
                            : "Tài khoản này sẽ được dùng để nhận hoàn tiền đơn COD.")
                            : "Lý do: " + note + ". Vui lòng cập nhật lại thông tin tài khoản.",
                    shop ? Map.of("shopId", saved.shopId().toString(), "status", target) : Map.of("status", target));
        }
        return withReviewContext(saved);
    }

    private BankAccountResponse withReviewContext(BankAccountResponse account) {
        List<String> expected = "SHOP".equals(account.ownerType()) ? accounts.approvedShopNames(account.shopId()) : List.of();
        return account.withReviewContext(account.ownerName(), expected);
    }

    private void requireShop(UUID shopId) {
        if (!accounts.shopExists(shopId)) throw new ApiException(HttpStatus.NOT_FOUND, "SHOP_NOT_FOUND", "Shop not found");
    }

    // ----- Kiểm tra định dạng -----

    record Normalized(String bankCode, String number, String holder) {
        boolean same(BankAccountResponse account) {
            return bankCode.equals(account.bankCode()) && number.equals(account.accountNumber())
                    && holder.equals(account.accountHolder()) && !"REJECTED".equals(account.status());
        }
    }

    static Normalized normalize(BankAccountRequest request) {
        String code = request.bankCode() == null ? "" : request.bankCode().strip().toUpperCase(Locale.ROOT);
        if (!VietnamBanks.supports(code)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BANK_CODE_INVALID", "Unsupported bank");
        }
        String number = request.accountNumber() == null ? "" : request.accountNumber().replaceAll("[\\s.-]", "");
        if (!number.matches("[0-9]{6,19}")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BANK_ACCOUNT_NUMBER_INVALID",
                    "Account number must be 6-19 digits");
        }
        String holder = holderKey(request.accountHolder());
        if (!holder.matches("[A-Z]+( [A-Z]+)*") || holder.length() < 2 || holder.length() > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BANK_ACCOUNT_HOLDER_INVALID",
                    "Account holder must contain letters only, as printed by the bank");
        }
        return new Normalized(code, number, holder);
    }

    /** "Nguyễn Văn  Đức" -> "NGUYEN VAN DUC": cách ngân hàng in tên chủ tài khoản. */
    static String holderKey(String raw) {
        if (raw == null) return "";
        String plain = Normalizer.normalize(raw.replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        return plain.toUpperCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
    }

    private static String last4(String number) { return number.substring(number.length() - 4); }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "BANK_ACCOUNT_NOT_FOUND", "No bank account on file");
    }
}
