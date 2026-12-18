package com.fashioncommerce.fashioncommercebackend.commerce.payment.vietqr;

import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.*;
import com.fashioncommerce.fashioncommercebackend.commerce.payment.PaymentMethodStrategy;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import java.security.SecureRandom;
import java.util.UUID;

@Component
@EnableConfigurationProperties(VietQrProperties.class)
public class VietQrStrategy implements PaymentMethodStrategy {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final VietQrProperties properties;
    private final VietQrRepository repository;
    public VietQrStrategy(VietQrProperties properties, VietQrRepository repository) {
        this.properties = properties; this.repository = repository;
    }
    @Override public PaymentMethod method() { return PaymentMethod.VIETQR; }
    @Override public PaymentMethodResponse availability(PaymentContext context) {
        boolean configured = properties.configured();
        boolean supported = context.amountMinor() > 0 && "VND".equals(context.currency());
        return new PaymentMethodResponse(method(), "Chuyển khoản VietQR", "SEPAY", configured,
                configured && supported, !configured ? PaymentMethodStatus.NOT_CONFIGURED
                        : supported ? PaymentMethodStatus.AVAILABLE : PaymentMethodStatus.AMOUNT_NOT_SUPPORTED,
                !configured ? "SePay webhook and bank configuration are required" : supported ? null : "VietQR requires a positive VND amount");
    }
    @Override public PaymentPreparation prepare(PaymentContext context) {
        byte[] random = new byte[10]; RANDOM.nextBytes(random);
        String code="FC"+java.util.HexFormat.of().withUpperCase().formatHex(random);
        return new PaymentPreparation("SEPAY", "PENDING", "PENDING_PAYMENT", "PENDING_PAYMENT",
                InventoryMode.RESERVE, context.now().plus(properties.paymentTtl()), code, null);
    }
    @Override public void registered(UUID orderId) { repository.register(orderId, properties); }
}
