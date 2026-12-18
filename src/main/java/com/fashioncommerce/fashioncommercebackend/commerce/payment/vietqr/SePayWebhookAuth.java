package com.fashioncommerce.fashioncommercebackend.commerce.payment.vietqr;

import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class SePayWebhookAuth {
    private final VietQrProperties config;
    public SePayWebhookAuth(VietQrProperties config) { this.config=config; }
    public void verify(VietQrProperties.Environment source,String timestamp,String signature,byte[] body) {
        if(!config.callbackConfigured(source))
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"SEPAY_NOT_CONFIGURED","Webhook secret is missing");
        try {
            long seconds=Long.parseLong(timestamp),now=Instant.now().getEpochSecond();
            if(seconds<now-300 || seconds>now+300 || body.length>65536 || signature==null
                    || !signature.matches("sha256=[0-9a-fA-F]{64}")) throw denied();
            Mac mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(config.webhookSecret(source).getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
            mac.update((timestamp+".").getBytes(StandardCharsets.UTF_8));
            if(!MessageDigest.isEqual(mac.doFinal(body),HexFormat.of().parseHex(signature.substring(7)))) throw denied();
        } catch(ApiException ex) { throw ex; }
        catch(Exception ex) { throw denied(); }
    }
    private static ApiException denied() { return new ApiException(HttpStatus.UNAUTHORIZED,"SEPAY_SIGNATURE_INVALID","Invalid SePay webhook signature"); }
}
