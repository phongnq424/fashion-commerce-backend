package com.fashioncommerce.fashioncommercebackend.commerce.payment.vietqr;

import com.fashioncommerce.fashioncommercebackend.security.principal.CurrentIdentity;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.Validator;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;

@RestController
public class VietQrController {
    private final SePayWebhookAuth auth;
    private final VietQrPaymentService payments;
    private final ObjectMapper json;
    private final Validator validator;
    public VietQrController(SePayWebhookAuth auth,VietQrPaymentService payments,ObjectMapper json,Validator validator) {
        this.auth=auth;this.payments=payments;this.json=json;this.validator=validator;
    }
    @GetMapping("/api/v1/payments/{paymentId}/vietqr")
    public VietQrPaymentService.PaymentView qr(Authentication identity,@PathVariable UUID paymentId) {
        return payments.view(CurrentIdentity.userId(identity).orElseThrow(),paymentId,true);
    }
    @GetMapping("/api/v1/payments/{paymentId}/vietqr/status")
    public VietQrPaymentService.PaymentView status(Authentication identity,@PathVariable UUID paymentId) {
        return payments.view(CurrentIdentity.userId(identity).orElseThrow(),paymentId,false);
    }
    @PostMapping(path="/api/v1/integrations/sepay/webhook",consumes="application/json")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Boolean> live(@RequestHeader(value="X-SePay-Timestamp",required=false) String timestamp,
            @RequestHeader(value="X-SePay-Signature",required=false) String signature,@RequestBody byte[] body) {
        return receive(VietQrProperties.Environment.PRODUCTION,timestamp,signature,body);
    }
    @PostMapping(path="/api/v1/integrations/sepay/test/webhook",consumes="application/json")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Boolean> test(@RequestHeader(value="X-SePay-Timestamp",required=false) String timestamp,
            @RequestHeader(value="X-SePay-Signature",required=false) String signature,@RequestBody byte[] body) {
        return receive(VietQrProperties.Environment.SANDBOX,timestamp,signature,body);
    }
    private Map<String,Boolean> receive(VietQrProperties.Environment source,String timestamp,String signature,byte[] raw) {
        auth.verify(source,timestamp,signature,raw);
        BankTransfer transfer;
        try {
            var node=json.readTree(raw);
            if(!node.path("id").isIntegralNumber() || !node.path("transferAmount").isIntegralNumber()) throw invalid();
            transfer=json.treeToValue(node,BankTransfer.class);
        }
        catch(Exception ex) { throw invalid(); }
        if(transfer==null || !validator.validate(transfer).isEmpty()) throw invalid();
        payments.receive(new VietQrPaymentService.Transfer(source.name()+":"+transfer.id(),transfer.code(),
                transfer.accountNumber(),transfer.transferAmount(),"in".equals(transfer.transferType())?"C":"D",
                transfer.content(),source.name(),transfer.gateway()));
        return Map.of("success",true);
    }
    private static ApiException invalid() { return new ApiException(HttpStatus.BAD_REQUEST,"SEPAY_PAYLOAD_INVALID","Invalid SePay transaction payload"); }
    @JsonIgnoreProperties(ignoreUnknown=true)
    public record BankTransfer(@NotNull @Positive Long id,@NotBlank @Size(max=40) String accountNumber,
            @NotNull @Positive Long transferAmount,@NotBlank @Pattern(regexp="in|out") String transferType,
            @NotBlank @Size(max=2000) String content,@Size(max=64) String code,@NotBlank @Size(max=60) String gateway) { }
}
