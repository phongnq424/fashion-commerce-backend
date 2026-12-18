package com.fashioncommerce.fashioncommercebackend.commerce.payment.vietqr;

import org.junit.jupiter.api.Test;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import static org.assertj.core.api.Assertions.*;

class SePayWebhookAuthTests {
    private final VietQrProperties config=SePayPaymentTests.config();
    private final SePayWebhookAuth auth=new SePayWebhookAuth(config);
    private final byte[] body="{\"id\":123,\"transferAmount\":159000}".getBytes(StandardCharsets.UTF_8);
    private String sign(String timestamp,byte[] bytes) throws Exception {
        Mac mac=Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(config.testWebhookSecret().getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        mac.update((timestamp+".").getBytes(StandardCharsets.UTF_8));
        return "sha256="+HexFormat.of().formatHex(mac.doFinal(bytes));
    }
    @Test void acceptsProviderSignatureOverOriginalBytes() throws Exception {
        String timestamp=""+Instant.now().getEpochSecond();
        auth.verify(VietQrProperties.Environment.SANDBOX,timestamp,sign(timestamp,body),body);
    }
    @Test void alteredAmountOrWhitespaceInvalidatesSignature() throws Exception {
        String timestamp=""+Instant.now().getEpochSecond(),signature=sign(timestamp,body);
        assertThatThrownBy(()->auth.verify(VietQrProperties.Environment.SANDBOX,timestamp,signature,"{\"id\":123,\"transferAmount\":159001}".getBytes(StandardCharsets.UTF_8))).hasMessageContaining("signature");
    }
    @Test void expiredAndFutureTimestampsAreRejected() throws Exception {
        for(long seconds:new long[]{-301,301}) {
            String timestamp=""+Instant.now().plusSeconds(seconds).getEpochSecond(),signature=sign(timestamp,body);
            assertThatThrownBy(()->auth.verify(VietQrProperties.Environment.SANDBOX,timestamp,signature,body)).hasMessageContaining("signature");
        }
    }
    @Test void missingSignatureAndCustomerBearerTokenAreRejected() {
        String timestamp=""+Instant.now().getEpochSecond();
        assertThatThrownBy(()->auth.verify(VietQrProperties.Environment.SANDBOX,timestamp,null,body)).hasMessageContaining("signature");
        assertThatThrownBy(()->auth.verify(VietQrProperties.Environment.SANDBOX,timestamp,"Bearer customer-jwt",body)).hasMessageContaining("signature");
    }
    @Test void testSignatureCannotAuthenticateLiveEndpoint() throws Exception {
        var dual=new VietQrProperties(true,null,"MBBank","0123456789","NAME",config.testWebhookSecret(),"different-live-secret-with-at-least-32-characters",null);
        String timestamp=""+Instant.now().getEpochSecond(),signature=sign(timestamp,body);
        assertThatThrownBy(()->new SePayWebhookAuth(dual).verify(VietQrProperties.Environment.PRODUCTION,timestamp,signature,body)).hasMessageContaining("signature");
    }
}
