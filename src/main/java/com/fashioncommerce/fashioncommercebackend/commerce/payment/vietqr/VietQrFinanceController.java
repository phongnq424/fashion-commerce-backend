package com.fashioncommerce.fashioncommercebackend.commerce.payment.vietqr;

import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.security.principal.CurrentIdentity;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnRepository;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountRepository;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/admin/payments/vietqr/cases")
@PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.payment.reconcile')")
public class VietQrFinanceController {
    private final VietQrRepository payments;
    private final ReturnRepository returns;
    private final BankAccountRepository banks;
    public VietQrFinanceController(VietQrRepository payments,ReturnRepository returns,BankAccountRepository banks){this.payments=payments;this.returns=returns;this.banks=banks;}
    @GetMapping("/{caseId}/refund-account")
    public BankAccountResponse refundAccount(@PathVariable UUID caseId) {
        var value=payments.refundCase(caseId,false).filter(VietQrRepository.RefundCase::requiresRefund)
                .orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"VIETQR_CASE_NOT_FOUND","Refund case not found"));
        return banks.forUser(value.buyerId()).orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"BANK_ACCOUNT_NOT_FOUND","Buyer refund account is missing"));
    }
    @GetMapping
    public SliceResponse<VietQrRepository.PaymentCase> cases(@RequestParam(defaultValue="OPEN") String status,
            @RequestParam(defaultValue="20") int limit,@RequestParam(defaultValue="0") int offset){
        if(!Set.of("OPEN","RESOLVED").contains(status)||limit<1||limit>100||offset<0)
            throw new ApiException(HttpStatus.BAD_REQUEST,"REQUEST_INVALID","Invalid case filter");
        var rows=payments.cases(status,limit+1,offset);
        return new SliceResponse<>(rows.size()>limit?rows.subList(0,limit):rows,limit,offset,rows.size()>limit);
    }
    @PostMapping("/{caseId}/resolve") @Transactional
    public Map<String,Object> resolve(Authentication identity,@PathVariable UUID caseId,@Valid @RequestBody Resolution request){
        if(request.note().strip().length()<10)
            throw new ApiException(HttpStatus.BAD_REQUEST,"REQUEST_INVALID","Resolution must contain at least 10 characters");
        UUID actor=CurrentIdentity.userId(identity).orElseThrow();
        var value=payments.refundCase(caseId,true).orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"VIETQR_CASE_NOT_FOUND","Case not found"));
        if(!"OPEN".equals(value.status())) throw new ApiException(HttpStatus.CONFLICT,"VIETQR_CASE_NOT_OPEN","Case already resolved");
        if(value.requiresRefund()) {
            if(request.refundReference()==null || request.refundReference().strip().length()<3)
                throw new ApiException(HttpStatus.BAD_REQUEST,"VIETQR_REFUND_REFERENCE_REQUIRED","Enter the completed bank refund reference");
            var account=banks.forUser(value.buyerId()).flatMap(a->banks.lock(a.id())).filter(BankAccountResponse::verified)
                    .orElseThrow(()->new ApiException(HttpStatus.CONFLICT,"REFUND_BANK_ACCOUNT_NOT_VERIFIED","Buyer refund bank account must be verified"));
            var bank=BankSnapshot.of(account);
            if(value.returnId()!=null) {
                var state=returns.forShopUpdate(value.shopId(),value.returnId()).orElseThrow();
                if(!"RECEIVED".equals(state.status()) || !"PAID".equals(state.paymentStatus())
                        || !"VIETQR".equals(state.paymentMethod()) || !value.paymentId().equals(state.paymentId()))
                    throw new ApiException(HttpStatus.CONFLICT,"RETURN_NOT_REFUNDABLE","Return is not ready for refund");
                String summary=request.note().strip();
                var refund=returns.refund(state,value.amount(),request.refundReference(),actor,java.time.Instant.now(),summary.substring(0,Math.min(500,summary.length())));
                returns.attachRefundAccount(refund.id(),bank);
                // No seller ledger movement now: pending returns block settlement; its existing refund catch-up
                // posts refunds exactly once when the system releases the order, including the Sandbox demo ledger.
            } else payments.cancellationRefund(value,request.refundReference().strip(),actor,bank);
        }
        if(!payments.resolve(caseId,actor,request.note().strip()))
            throw new ApiException(HttpStatus.CONFLICT,"VIETQR_CASE_NOT_OPEN","Case is missing or already resolved");
        return Map.of("id",caseId,"status","RESOLVED");
    }
    public record Resolution(@NotBlank @Size(min=10,max=2000) String note,@Size(max=160) String refundReference) { }
}
