package com.fashioncommerce.fashioncommercebackend.finance;

import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankAccountResponse;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankSnapshot;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountRepository;
import com.fashioncommerce.fashioncommercebackend.common.audit.AuditLogRepository;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.finance.FinanceDtos.*;
import com.fashioncommerce.fashioncommercebackend.finance.ShopFinanceRepository.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

@Service
public class ShopFinanceService {
    private static final ZoneId REPORT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Set<String> ENTRY_TYPES = Set.of("SALE_CREDIT", "PLATFORM_FEE", "SHIPPING_FEE", "REFUND_DEBIT",
            "FEE_REVERSAL", "PAYOUT_RESERVED", "PAYOUT_RELEASED", "PAYOUT_PAID");
    private static final Set<String> PAYOUT_STATUSES = Set.of("REQUESTED", "APPROVED", "REJECTED", "PAID", "CANCELLED");
    private final ShopFinanceRepository finances;
    private final AuditLogRepository audit;
    private final NotificationRepository notifications;
    private final BankAccountRepository bankAccounts;

    public ShopFinanceService(ShopFinanceRepository finances, AuditLogRepository audit,
                              NotificationRepository notifications, BankAccountRepository bankAccounts) {
        this.finances = finances; this.audit = audit; this.notifications = notifications;
        this.bankAccounts = bankAccounts;
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.sales.read')")
    public FinanceAccountResponse account(UUID shopId) { requireShop(shopId); return finances.account(shopId); }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.sales.read')")
    public FinanceSettingsResponse settings(UUID shopId) {
        requireShop(shopId); return finances.settings(shopId).orElseThrow(ShopFinanceService::shopNotFound);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.sales.read')")
    public SliceResponse<FinanceEntryResponse> entries(UUID shopId, String type, int limit, int offset) {
        page(limit, offset); requireShop(shopId);
        String normalized = optional(type, ENTRY_TYPES, "FINANCE_ENTRY_TYPE_INVALID");
        List<FinanceEntryResponse> rows = finances.entries(shopId, normalized, limit + 1, offset);
        return slice(rows, limit, offset);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.sales.read')")
    public SliceResponse<SettlementResponse> settlements(UUID shopId, int limit, int offset) {
        page(limit, offset); requireShop(shopId);
        return slice(finances.settlements(shopId, limit + 1, offset), limit, offset);
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.payout.request')")
    public PayoutResponse requestPayout(UUID actor, UUID shopId, String idempotencyKey,
                                       CreatePayoutRequest request) {
        requireShop(shopId);
        String key = idempotencyKey == null ? "" : idempotencyKey.strip();
        if (!key.matches("[A-Za-z0-9._:-]{8,128}")) {
            throw bad("IDEMPOTENCY_KEY_INVALID", "Idempotency-Key must be 8-128 URL-safe characters");
        }
        Optional<PayoutResponse> existing = finances.payoutByKey(shopId, key);
        if (existing.isPresent()) {
            if (existing.get().amountMinor() != request.amountMinor()) {
                throw conflict("PAYOUT_IDEMPOTENCY_CONFLICT", "Idempotency key was used for a different payout");
            }
            return existing.get();
        }
        // Chỉ chi tiền vào tài khoản đã được tài chính nền tảng xác minh; lệnh giữ ảnh chụp tài khoản lúc tạo.
        BankAccountResponse bank = bankAccounts.forShop(shopId).filter(BankAccountResponse::verified)
                .orElseThrow(() -> conflict("PAYOUT_BANK_ACCOUNT_NOT_VERIFIED",
                        "Add a bank account and wait for it to be verified before requesting a payout"));
        try {
            PayoutResponse response = finances.createPayout(actor, shopId, key,
                    request.amountMinor(), request.note(), BankSnapshot.of(bank));
            audit.record(actor, shopId, "SHOP_PAYOUT_REQUESTED", "SHOP_PAYOUT", response.id(),
                    Map.of("amountMinor", response.amountMinor(), "currency", response.currency()));
            return response;
        } catch (FinanceRuleException ex) {
            throw switch (ex.code()) {
                case "PAYOUT_BELOW_MINIMUM" -> new ApiException(HttpStatus.UNPROCESSABLE_CONTENT,
                        ex.code(), "Payout amount is below the shop minimum");
                case "PAYOUT_BALANCE_INSUFFICIENT" -> new ApiException(HttpStatus.CONFLICT,
                        ex.code(), "Available balance is insufficient");
                default -> conflict(ex.code(), "Idempotency key was used for a different payout");
            };
        }
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.sales.read')")
    public SliceResponse<PayoutResponse> payouts(UUID shopId, String status, int limit, int offset) {
        page(limit, offset); requireShop(shopId);
        String normalized = optional(status, PAYOUT_STATUSES, "PAYOUT_STATUS_INVALID");
        return slice(finances.payoutsForShop(shopId, normalized, limit + 1, offset), limit, offset);
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.payout.request')")
    public PayoutResponse cancelPayout(UUID actor, UUID shopId, UUID payoutId, PayoutDecisionRequest request) {
        PayoutState state = finances.lockPayout(payoutId, shopId).orElseThrow(ShopFinanceService::payoutNotFound);
        requireVersion(state.version(), request.expectedVersion());
        if ("CANCELLED".equals(state.status())) return requiredPayout(payoutId);
        if (!"REQUESTED".equals(state.status())) throw conflict("PAYOUT_NOT_CANCELLABLE", "Payout can no longer be cancelled");
        finances.cancelPayout(state, actor, request.note().strip(), Instant.now());
        audit.record(actor, shopId, "SHOP_PAYOUT_CANCELLED", "SHOP_PAYOUT", payoutId,
                Map.of("amountMinor", state.amount(), "reason", request.note().strip()));
        return requiredPayout(payoutId);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.sales.read')")
    public SalesReportResponse salesReport(UUID shopId, LocalDate from, LocalDate to) {
        requireShop(shopId); PeriodRange range = range(from, to);
        return new SalesReportResponse(shopId, "VND", range.period(),
                finances.orderMetrics(shopId, range.from(), range.toExclusive()),
                finances.financialMetrics(shopId, range.from(), range.toExclusive()),
                finances.dailySales(shopId, range.from(), range.toExclusive()));
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.sales.read')")
    public List<TopProductResponse> topProducts(UUID shopId, LocalDate from, LocalDate to, int limit) {
        if (limit < 1 || limit > 100) throw bad("PAGINATION_INVALID", "Limit must be 1-100");
        requireShop(shopId); PeriodRange range = range(from, to);
        return finances.topProducts(shopId, range.from(), range.toExclusive(), limit);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.sales.read')")
    public List<OrderStatusResponse> orderStatuses(UUID shopId, LocalDate from, LocalDate to) {
        requireShop(shopId); PeriodRange range = range(from, to);
        return finances.orderStatuses(shopId, range.from(), range.toExclusive());
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.sales.read')")
    public String exportLedgerCsv(UUID shopId, LocalDate from, LocalDate to) {
        requireShop(shopId); PeriodRange range = range(from, to);
        List<FinanceEntryResponse> rows = finances.entriesForExport(shopId, range.from(), range.toExclusive(), 50_001);
        if (rows.size() > 50_000) throw new ApiException(HttpStatus.CONTENT_TOO_LARGE,
                "FINANCE_EXPORT_TOO_LARGE", "Export exceeds 50,000 rows; use a shorter period");
        StringBuilder csv = new StringBuilder("occurredAt,type,amountMinor,balanceAfterMinor,currency,referenceType,referenceId,description\r\n");
        for (FinanceEntryResponse row : rows) {
            csv.append(row.occurredAt()).append(',').append(row.type()).append(',').append(row.amountMinor())
                    .append(',').append(row.balanceAfterMinor()).append(',').append(row.currency()).append(',')
                    .append(row.referenceType()).append(',').append(row.referenceId()).append(',')
                    .append(csv(row.description())).append("\r\n");
        }
        return csv.toString();
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.finance.manage')")
    public SliceResponse<PayoutResponse> adminPayouts(String status, int limit, int offset) {
        page(limit, offset);
        String normalized = optional(status, PAYOUT_STATUSES, "PAYOUT_STATUS_INVALID");
        return slice(finances.payoutsForAdmin(normalized, limit + 1, offset), limit, offset);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.finance.manage')")
    public PayoutResponse approvePayout(UUID actor, UUID payoutId, PayoutDecisionRequest request) {
        PayoutState state = financePayout(payoutId, request.expectedVersion());
        if ("APPROVED".equals(state.status())) return requiredPayout(payoutId);
        if (!"REQUESTED".equals(state.status())) throw conflict("PAYOUT_NOT_APPROVABLE", "Payout cannot be approved");
        finances.approvePayout(state, actor, request.note().strip(), Instant.now());
        payoutAuditAndNotify(actor, state, "APPROVED", request.note());
        return requiredPayout(payoutId);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.finance.manage')")
    public PayoutResponse rejectPayout(UUID actor, UUID payoutId, PayoutDecisionRequest request) {
        PayoutState state = financePayout(payoutId, request.expectedVersion());
        if ("REJECTED".equals(state.status())) return requiredPayout(payoutId);
        if (!Set.of("REQUESTED", "APPROVED").contains(state.status())) {
            throw conflict("PAYOUT_NOT_REJECTABLE", "Payout cannot be rejected");
        }
        finances.rejectPayout(state, actor, request.note().strip(), Instant.now());
        payoutAuditAndNotify(actor, state, "REJECTED", request.note());
        return requiredPayout(payoutId);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.finance.manage')")
    public PayoutResponse markPaid(UUID actor, UUID payoutId, MarkPayoutPaidRequest request) {
        PayoutState state = financePayout(payoutId, request.expectedVersion());
        if ("PAID".equals(state.status())) {
            PayoutResponse existing = requiredPayout(payoutId);
            if (request.paymentReference().strip().equals(existing.paymentReference())) return existing;
            throw conflict("PAYOUT_ALREADY_PAID", "Payout was paid with a different reference");
        }
        if (!"APPROVED".equals(state.status())) throw conflict("PAYOUT_NOT_PAYABLE", "Payout must be approved first");
        Instant at = request.paidAt() == null ? Instant.now() : request.paidAt();
        if (at.isAfter(Instant.now().plusSeconds(300))) throw bad("PAYOUT_TIME_INVALID", "Paid time cannot be in the future");
        finances.markPayoutPaid(state, actor, request.paymentReference(), request.note(), at);
        payoutAuditAndNotify(actor, state, "PAID", request.note());
        return requiredPayout(payoutId);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.finance.manage')")
    public FinanceSettingsResponse updateSettings(UUID actor, UUID shopId, UpdateFinanceSettingsRequest request) {
        requireShop(shopId);
        SettingsState state = finances.lockSettings(shopId).orElseThrow(ShopFinanceService::shopNotFound);
        requireVersion(state.version(), request.expectedVersion());
        if (!finances.updateSettings(shopId, request.platformFeeRateBp(), request.minimumPayoutMinor(),
                state.version(), actor)) throw versionConflict();
        audit.record(actor, shopId, "SHOP_FINANCE_SETTINGS_UPDATED", "SHOP", shopId,
                Map.of("feeRateBp", request.platformFeeRateBp(), "minimumPayoutMinor", request.minimumPayoutMinor()));
        return finances.settings(shopId).orElseThrow();
    }

    // settings() also initializes missing defaults, so this transaction must permit writes.
    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.finance.manage')")
    public FinanceSettingsResponse adminSettings(UUID shopId) {
        requireShop(shopId);
        return finances.settings(shopId).orElseThrow();
    }

    // account() initializes missing finance rows, so this transaction must permit writes.
    @Transactional
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.finance.manage')")
    public AdminShopOverviewResponse adminOverview(UUID shopId) {
        requireShop(shopId);
        PeriodRange recent = range(null, null);
        Instant since = Instant.EPOCH, until = recent.toExclusive();
        return new AdminShopOverviewResponse(shopId, "VND", finances.account(shopId), recent.period(),
                finances.orderMetrics(shopId, recent.from(), until),
                finances.financialMetrics(shopId, recent.from(), until),
                finances.orderMetrics(shopId, since, until),
                finances.financialMetrics(shopId, since, until),
                finances.orderStatuses(shopId, since, until));
    }

    private void payoutAuditAndNotify(UUID actor, PayoutState state, String target, String note) {
        audit.record(actor, state.shopId(), "SHOP_PAYOUT_" + target, "SHOP_PAYOUT", state.id(),
                Map.of("amountMinor", state.amount(), "status", target));
        notifications.create(finances.shopOwner(state.shopId()), "SHOP_PAYOUT_" + target,
                "Payout " + target.toLowerCase(Locale.ROOT),
                note == null || note.isBlank() ? "Payout status changed to " + target : note.strip(),
                Map.of("payoutId", state.id().toString(), "shopId", state.shopId().toString(), "status", target));
    }
    private PayoutState financePayout(UUID id, long version) {
        PayoutState state = finances.lockPayout(id, null).orElseThrow(ShopFinanceService::payoutNotFound);
        requireVersion(state.version(), version); return state;
    }
    private PayoutResponse requiredPayout(UUID id) { return finances.payout(id).orElseThrow(ShopFinanceService::payoutNotFound); }
    private void requireShop(UUID id) { if (!finances.shopExists(id)) throw shopNotFound(); }
    private static PeriodRange range(LocalDate from, LocalDate to) {
        LocalDate end = to == null ? LocalDate.now(REPORT_ZONE) : to;
        LocalDate start = from == null ? end.minusDays(29) : from;
        if (end.isBefore(start) || start.plusDays(365).isBefore(end)) {
            throw bad("REPORT_PERIOD_INVALID", "Report period must be ordered and at most 366 days");
        }
        return new PeriodRange(start.atStartOfDay(REPORT_ZONE).toInstant(),
                end.plusDays(1).atStartOfDay(REPORT_ZONE).toInstant(),
                new ReportPeriod(start, end, REPORT_ZONE.getId()));
    }
    private static String optional(String value, Set<String> allowed, String code) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.strip().toUpperCase(Locale.ROOT);
        if (!allowed.contains(normalized)) throw bad(code, "Unsupported filter value");
        return normalized;
    }
    private static String csv(String value) {
        if (value == null) return "";
        return "\"" + value.replace("\"", "\"\"").replace("\r", " ").replace("\n", " ") + "\"";
    }
    private static void page(int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) throw bad("PAGINATION_INVALID", "Invalid pagination");
    }
    private static <T> SliceResponse<T> slice(List<T> rows, int limit, int offset) {
        boolean more = rows.size() > limit;
        return new SliceResponse<>(more ? rows.subList(0, limit) : rows, limit, offset, more);
    }
    private static void requireVersion(long actual, long expected) { if (actual != expected) throw versionConflict(); }
    private static ApiException shopNotFound() { return new ApiException(HttpStatus.NOT_FOUND, "SHOP_NOT_FOUND", "Shop not found"); }
    private static ApiException payoutNotFound() { return new ApiException(HttpStatus.NOT_FOUND, "PAYOUT_NOT_FOUND", "Payout not found"); }
    private static ApiException versionConflict() { return conflict("FINANCE_VERSION_CONFLICT", "Resource changed; reload and retry"); }
    private static ApiException bad(String code, String message) { return new ApiException(HttpStatus.BAD_REQUEST, code, message); }
    private static ApiException conflict(String code, String message) { return new ApiException(HttpStatus.CONFLICT, code, message); }
    private record PeriodRange(Instant from, Instant toExclusive, ReportPeriod period) { }
}
