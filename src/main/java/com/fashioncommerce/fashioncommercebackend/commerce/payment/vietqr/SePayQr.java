package com.fashioncommerce.fashioncommercebackend.commerce.payment.vietqr;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Official SePay QR image endpoint. All money/account values come from the immutable payment snapshot. */
final class SePayQr {
    private SePayQr() { }
    static String imageUrl(VietQrRepository.Request request) {
        return "https://vietqr.app/img?acc="+encode(request.bankAccount())+"&bank="+encode(request.bankCode())
                +"&amount="+request.amount()+"&des="+encode(request.content());
    }
    private static String encode(String value) { return URLEncoder.encode(value,StandardCharsets.UTF_8); }
}
