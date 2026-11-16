package com.fashioncommerce.fashioncommercebackend.finance;

import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.finance.FinanceDtos.*;
import com.fashioncommerce.fashioncommercebackend.security.principal.CurrentIdentity;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/shops/{shopId}")
public class ShopFinanceController {
    private final ShopFinanceService service;
    public ShopFinanceController(ShopFinanceService service) { this.service = service; }

    @GetMapping("/finance/account")
    public FinanceAccountResponse account(@PathVariable UUID shopId) { return service.account(shopId); }
    @GetMapping("/finance/settings")
    public FinanceSettingsResponse settings(@PathVariable UUID shopId) { return service.settings(shopId); }
    @GetMapping("/finance/transactions")
    public SliceResponse<FinanceEntryResponse> transactions(
            @PathVariable UUID shopId, @RequestParam(required = false) String type,
            @RequestParam(defaultValue = "20") int limit, @RequestParam(defaultValue = "0") int offset) {
        return service.entries(shopId, type, limit, offset);
    }
    @GetMapping("/finance/settlements")
    public SliceResponse<SettlementResponse> settlements(
            @PathVariable UUID shopId, @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return service.settlements(shopId, limit, offset);
    }
    @PostMapping("/finance/payouts")
    @ResponseStatus(HttpStatus.CREATED)
    public PayoutResponse requestPayout(Authentication identity, @PathVariable UUID shopId,
                                        @RequestHeader("Idempotency-Key") String idempotencyKey,
                                        @Valid @RequestBody CreatePayoutRequest request) {
        return service.requestPayout(user(identity), shopId, idempotencyKey, request);
    }
    @GetMapping("/finance/payouts")
    public SliceResponse<PayoutResponse> payouts(
            @PathVariable UUID shopId, @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "20") int limit, @RequestParam(defaultValue = "0") int offset) {
        return service.payouts(shopId, status, limit, offset);
    }
    @PostMapping("/finance/payouts/{payoutId}/cancel")
    public PayoutResponse cancelPayout(Authentication identity, @PathVariable UUID shopId,
                                       @PathVariable UUID payoutId,
                                       @Valid @RequestBody PayoutDecisionRequest request) {
        return service.cancelPayout(user(identity), shopId, payoutId, request);
    }

    @GetMapping("/reports/sales")
    public SalesReportResponse sales(@PathVariable UUID shopId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.salesReport(shopId, from, to);
    }
    @GetMapping("/reports/top-products")
    public List<TopProductResponse> topProducts(@PathVariable UUID shopId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "10") int limit) {
        return service.topProducts(shopId, from, to, limit);
    }
    @GetMapping("/reports/order-statuses")
    public List<OrderStatusResponse> orderStatuses(@PathVariable UUID shopId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.orderStatuses(shopId, from, to);
    }
    @GetMapping(value = "/reports/finance.csv", produces = "text/csv")
    public ResponseEntity<String> export(Authentication identity, @PathVariable UUID shopId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        String filename = "shop-finance-" + shopId + ".csv";
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"" + filename + "\"").body(service.exportLedgerCsv(shopId, from, to));
    }
    private static UUID user(Authentication identity) { return CurrentIdentity.userId(identity).orElseThrow(); }
}
