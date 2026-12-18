package com.fashioncommerce.fashioncommercebackend.finance;

import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.finance.FinanceDtos.*;
import com.fashioncommerce.fashioncommercebackend.security.principal.CurrentIdentity;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/finance")
public class AdminFinanceController {
    private final ShopFinanceService service;
    public AdminFinanceController(ShopFinanceService service) { this.service = service; }

    @GetMapping("/payouts")
    public SliceResponse<PayoutResponse> payouts(@RequestParam(required = false) String status,
                                                 @RequestParam(defaultValue = "20") int limit,
                                                 @RequestParam(defaultValue = "0") int offset) {
        return service.adminPayouts(status, limit, offset);
    }
    @PostMapping("/payouts/{payoutId}/approve")
    public PayoutResponse approve(Authentication identity, @PathVariable UUID payoutId,
                                  @Valid @RequestBody PayoutDecisionRequest request) {
        return service.approvePayout(user(identity), payoutId, request);
    }
    @PostMapping("/payouts/{payoutId}/reject")
    public PayoutResponse reject(Authentication identity, @PathVariable UUID payoutId,
                                 @Valid @RequestBody PayoutDecisionRequest request) {
        return service.rejectPayout(user(identity), payoutId, request);
    }
    @PostMapping("/payouts/{payoutId}/paid")
    public PayoutResponse paid(Authentication identity, @PathVariable UUID payoutId,
                               @Valid @RequestBody MarkPayoutPaidRequest request) {
        return service.markPaid(user(identity), payoutId, request);
    }
    @GetMapping("/shops/{shopId}/overview")
    public AdminShopOverviewResponse overview(@PathVariable UUID shopId) {
        return service.adminOverview(shopId);
    }
    @GetMapping("/shops/{shopId}/settings")
    public FinanceSettingsResponse settings(@PathVariable UUID shopId) {
        return service.adminSettings(shopId);
    }
    @PutMapping("/shops/{shopId}/settings")
    public FinanceSettingsResponse updateSettings(Authentication identity, @PathVariable UUID shopId,
                                                   @Valid @RequestBody UpdateFinanceSettingsRequest request) {
        return service.updateSettings(user(identity), shopId, request);
    }
    private static UUID user(Authentication identity) { return CurrentIdentity.userId(identity).orElseThrow(); }
}
