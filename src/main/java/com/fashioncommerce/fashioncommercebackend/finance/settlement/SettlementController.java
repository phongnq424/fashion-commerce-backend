package com.fashioncommerce.fashioncommercebackend.finance.settlement;

import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.finance.settlement.SettlementReleaseService.RunResult;
import com.fashioncommerce.fashioncommercebackend.finance.settlement.SettlementRepository.ReleaseResponse;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
public class SettlementController {
    private final SettlementReleaseService service;

    public SettlementController(SettlementReleaseService service) { this.service = service; }

    @GetMapping("/api/v1/admin/settlements/releases")
    public SliceResponse<ReleaseResponse> adminReleases(@RequestParam(required = false) UUID shopId,
                                                        @RequestParam(defaultValue = "20") int limit,
                                                        @RequestParam(defaultValue = "0") int offset) {
        return service.adminReleases(shopId, limit, offset);
    }

    /** Runs the system eligibility check now; it releases only what already meets every condition. */
    @PostMapping("/api/v1/admin/settlements/run")
    public RunResult run() { return service.runNow(); }

    @GetMapping("/api/v1/shops/{shopId}/settlement-releases")
    public SliceResponse<ReleaseResponse> shopReleases(@PathVariable UUID shopId,
                                                       @RequestParam(defaultValue = "20") int limit,
                                                       @RequestParam(defaultValue = "0") int offset) {
        return service.shopReleases(shopId, limit, offset);
    }
}
