package com.fashioncommerce.fashioncommercebackend.commerce.payment.vietqr;

import org.springframework.boot.context.properties.ConfigurationProperties;
import java.time.Duration;

@ConfigurationProperties("payments.vietqr")
public record VietQrProperties(boolean enabled, Environment environment, String bankCode, String bankAccount,
        String accountName, String testWebhookSecret, String liveWebhookSecret, Duration paymentTtl) {
    public enum Environment { SANDBOX, PRODUCTION }
    public VietQrProperties {
        environment = environment == null ? Environment.SANDBOX : environment;
        paymentTtl = paymentTtl == null ? Duration.ofMinutes(10) : paymentTtl;
        if(paymentTtl.compareTo(Duration.ofMinutes(1))<0 || paymentTtl.compareTo(Duration.ofMinutes(30))>0)
            throw new IllegalArgumentException("VietQR payment TTL must be between 1 and 30 minutes");
        if(present(testWebhookSecret) && testWebhookSecret.equals(liveWebhookSecret))
            throw new IllegalArgumentException("SePay Test and Live webhook secrets must be different");
    }
    public String webhookSecret(Environment source) { return source==Environment.SANDBOX?testWebhookSecret:liveWebhookSecret; }
    public boolean callbackConfigured(Environment source) {
        String secret=webhookSecret(source);
        return present(secret) && secret.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>=32;
    }
    public boolean configured() {
        return enabled && present(bankCode) && bankCode.matches("[A-Za-z0-9]{2,30}")
                && present(bankAccount) && bankAccount.matches("[0-9]{1,40}") && present(accountName) && accountName.length()<=180
                && callbackConfigured(environment);
    }
    @Override public String toString() { return "VietQrProperties[enabled="+enabled+",environment="+environment+",secrets=REDACTED]"; }
    private static boolean present(String v) { return v!=null && !v.isBlank(); }
}
