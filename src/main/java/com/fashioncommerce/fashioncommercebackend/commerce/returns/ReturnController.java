package com.fashioncommerce.fashioncommercebackend.commerce.returns;

import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.CreateReturnRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.DecideReturnRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.DispatchReturnRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.ManualCodRefundRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.ReceiveReturnRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.ReturnResponse;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.ReturnSummaryResponse;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankAccountResponse;
import com.fashioncommerce.fashioncommercebackend.common.asset.MediaUploadService.MediaResponse;
import com.fashioncommerce.fashioncommercebackend.security.principal.CurrentIdentity;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class ReturnController {
    private final ReturnService service;
    private final ReturnMediaService media;

    public ReturnController(ReturnService service, ReturnMediaService media) {
        this.service = service;
        this.media = media;
    }

    @PostMapping(value = "/shop-orders/{shopOrderId}/return-evidence", consumes = "multipart/form-data")
    public MediaResponse uploadEvidence(Authentication authentication, @PathVariable UUID shopOrderId,
                                        @RequestPart("file") MultipartFile file) {
        return media.upload(userId(authentication), shopOrderId, file);
    }

    @GetMapping("/returns/{returnId}/evidence/{index}/url")
    public MediaResponse buyerEvidenceUrl(Authentication authentication, @PathVariable UUID returnId,
                                          @PathVariable int index) {
        return media.buyerUrl(userId(authentication), returnId, index);
    }

    @GetMapping("/shops/{shopId}/returns/{returnId}/evidence/{index}/url")
    public MediaResponse shopEvidenceUrl(@PathVariable UUID shopId, @PathVariable UUID returnId,
                                         @PathVariable int index) {
        return media.shopUrl(shopId, returnId, index);
    }

    @PostMapping("/returns")
    @ResponseStatus(HttpStatus.CREATED)
    public ReturnResponse create(Authentication authentication, @Valid @RequestBody CreateReturnRequest request) {
        return service.create(userId(authentication), request);
    }

    @GetMapping("/returns")
    public SliceResponse<ReturnSummaryResponse> buyerList(Authentication authentication,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return service.buyerList(userId(authentication), limit, offset);
    }

    @GetMapping("/returns/{returnId}")
    public ReturnResponse buyerDetail(Authentication authentication, @PathVariable UUID returnId) {
        return service.buyerDetail(userId(authentication), returnId);
    }

    @PostMapping("/returns/{returnId}/cancel")
    public ReturnResponse cancel(Authentication authentication, @PathVariable UUID returnId) {
        return service.cancel(userId(authentication), returnId);
    }

    @PostMapping("/returns/{returnId}/dispatch")
    public ReturnResponse dispatch(Authentication authentication, @PathVariable UUID returnId,
            @Valid @RequestBody DispatchReturnRequest request) {
        return service.dispatch(userId(authentication), returnId, request);
    }

    @GetMapping("/shops/{shopId}/returns")
    public SliceResponse<ReturnSummaryResponse> shopList(@PathVariable UUID shopId,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return service.shopList(shopId, limit, offset);
    }

    @GetMapping("/shops/{shopId}/returns/{returnId}")
    public ReturnResponse shopDetail(@PathVariable UUID shopId, @PathVariable UUID returnId) {
        return service.shopDetail(shopId, returnId);
    }

    @PostMapping("/shops/{shopId}/returns/{returnId}/decision")
    public ReturnResponse decide(Authentication authentication, @PathVariable UUID shopId,
            @PathVariable UUID returnId, @Valid @RequestBody DecideReturnRequest request) {
        return service.decide(userId(authentication), shopId, returnId, request);
    }

    @PostMapping("/shops/{shopId}/returns/{returnId}/receive")
    public ReturnResponse receive(Authentication authentication, @PathVariable UUID shopId,
            @PathVariable UUID returnId, @Valid @RequestBody(required = false) ReceiveReturnRequest request) {
        ReceiveReturnRequest body = request == null ? new ReceiveReturnRequest(null, null) : request;
        return service.receive(userId(authentication), shopId, returnId, body);
    }

    @GetMapping("/shops/{shopId}/returns/{returnId}/refund-account")
    public BankAccountResponse refundAccount(@PathVariable UUID shopId, @PathVariable UUID returnId) {
        return service.refundAccount(shopId, returnId);
    }

    @PostMapping("/shops/{shopId}/returns/{returnId}/manual-cod-refund")
    public ReturnResponse refund(Authentication authentication, @PathVariable UUID shopId,
            @PathVariable UUID returnId, @Valid @RequestBody ManualCodRefundRequest request) {
        return service.manualCodRefund(userId(authentication), shopId, returnId, request);
    }

    private static UUID userId(Authentication authentication) {
        return CurrentIdentity.userId(authentication).orElseThrow();
    }
}
