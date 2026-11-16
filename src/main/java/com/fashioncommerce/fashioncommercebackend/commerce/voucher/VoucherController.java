package com.fashioncommerce.fashioncommercebackend.commerce.voucher;

import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.AvailableVoucherResponse;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.ChangeVoucherStatusRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.CreateVoucherRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.UpdateVoucherRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.voucher.VoucherDtos.VoucherResponse;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.security.principal.CurrentIdentity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Validated
@RestController
@RequestMapping("/api/v1")
public class VoucherController {
    private final VoucherService service;

    public VoucherController(VoucherService service) {
        this.service = service;
    }

    @PostMapping("/shops/{shopId}/vouchers")
    @ResponseStatus(HttpStatus.CREATED)
    public VoucherResponse create(Authentication authentication, @PathVariable UUID shopId,
            @Valid @RequestBody CreateVoucherRequest request) {
        return service.create(userId(authentication), shopId, request);
    }

    @GetMapping("/shops/{shopId}/vouchers")
    public SliceResponse<VoucherResponse> list(@PathVariable UUID shopId,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return service.list(shopId, limit, offset);
    }

    @GetMapping("/shops/{shopId}/vouchers/{voucherId}")
    public VoucherResponse detail(@PathVariable UUID shopId, @PathVariable UUID voucherId) {
        return service.detail(shopId, voucherId);
    }

    @PutMapping("/shops/{shopId}/vouchers/{voucherId}")
    public VoucherResponse update(Authentication authentication, @PathVariable UUID shopId,
            @PathVariable UUID voucherId, @Valid @RequestBody UpdateVoucherRequest request) {
        return service.update(userId(authentication), shopId, voucherId, request);
    }

    @PostMapping("/shops/{shopId}/vouchers/{voucherId}/activate")
    public VoucherResponse activate(Authentication authentication, @PathVariable UUID shopId,
            @PathVariable UUID voucherId, @Valid @RequestBody ChangeVoucherStatusRequest request) {
        return service.changeStatus(userId(authentication), shopId, voucherId, request, true);
    }

    @PostMapping("/shops/{shopId}/vouchers/{voucherId}/deactivate")
    public VoucherResponse deactivate(Authentication authentication, @PathVariable UUID shopId,
            @PathVariable UUID voucherId, @Valid @RequestBody ChangeVoucherStatusRequest request) {
        return service.changeStatus(userId(authentication), shopId, voucherId, request, false);
    }

    @GetMapping("/vouchers/available")
    public List<AvailableVoucherResponse> available(Authentication authentication,
            @RequestParam UUID shopId,
            @RequestParam @PositiveOrZero long subtotalMinor,
            @RequestParam(defaultValue = "0") @PositiveOrZero long shippingFeeMinor) {
        return service.available(userId(authentication), shopId, subtotalMinor, shippingFeeMinor);
    }

    private static UUID userId(Authentication authentication) {
        return CurrentIdentity.userId(authentication).orElseThrow();
    }
}
