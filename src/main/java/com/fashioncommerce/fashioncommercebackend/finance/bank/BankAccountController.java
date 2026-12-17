package com.fashioncommerce.fashioncommercebackend.finance.bank;

import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankAccountDecisionRequest;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankAccountRequest;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankAccountResponse;
import com.fashioncommerce.fashioncommercebackend.security.principal.CurrentIdentity;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 *   GET  /banks                                             danh sách ngân hàng hỗ trợ
 *   GET|PUT /shops/{shopId}/finance/bank-account            tài khoản nhận doanh thu của shop
 *   GET|PUT /users/me/bank-account                          tài khoản nhận hoàn tiền COD của người mua
 *   GET  /admin/finance/bank-accounts?status=               tài chính nền tảng: danh sách cần xác minh
 *   POST /admin/finance/bank-accounts/{id}/verify|reject    { expectedVersion, note }
 */
@RestController
public class BankAccountController {
    private final BankAccountService service;

    public BankAccountController(BankAccountService service) { this.service = service; }

    @GetMapping("/api/v1/banks")
    public List<VietnamBanks.Bank> banks() { return service.banks(); }

    @GetMapping("/api/v1/shops/{shopId}/finance/bank-account")
    public BankAccountResponse shopAccount(@PathVariable UUID shopId) { return service.shopAccount(shopId); }

    @PutMapping("/api/v1/shops/{shopId}/finance/bank-account")
    public BankAccountResponse saveShopAccount(Authentication identity, @PathVariable UUID shopId,
                                               @Valid @RequestBody BankAccountRequest request) {
        return service.saveShopAccount(user(identity), shopId, request);
    }

    @GetMapping("/api/v1/users/me/bank-account")
    public BankAccountResponse myAccount(Authentication identity) { return service.myAccount(user(identity)); }

    @PutMapping("/api/v1/users/me/bank-account")
    public BankAccountResponse saveMyAccount(Authentication identity, @Valid @RequestBody BankAccountRequest request) {
        return service.saveMyAccount(user(identity), request);
    }

    @GetMapping("/api/v1/admin/finance/bank-accounts")
    public SliceResponse<BankAccountResponse> adminList(@RequestParam(required = false) String status,
                                                        @RequestParam(defaultValue = "20") int limit,
                                                        @RequestParam(defaultValue = "0") int offset) {
        return service.adminList(status, limit, offset);
    }

    @PostMapping("/api/v1/admin/finance/bank-accounts/{id}/verify")
    public BankAccountResponse verify(Authentication identity, @PathVariable UUID id,
                                      @Valid @RequestBody BankAccountDecisionRequest request) {
        return service.verify(user(identity), id, request);
    }

    @PostMapping("/api/v1/admin/finance/bank-accounts/{id}/reject")
    public BankAccountResponse reject(Authentication identity, @PathVariable UUID id,
                                      @Valid @RequestBody BankAccountDecisionRequest request) {
        return service.reject(user(identity), id, request);
    }

    private static UUID user(Authentication identity) { return CurrentIdentity.userId(identity).orElseThrow(); }
}
