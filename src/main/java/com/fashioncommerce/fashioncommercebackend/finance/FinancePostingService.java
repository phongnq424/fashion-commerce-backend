package com.fashioncommerce.fashioncommercebackend.finance;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/** Internal transaction participant; never exposed as an authorization boundary. */
@Service
public class FinancePostingService {
    private final ShopFinanceRepository finances;
    public FinancePostingService(ShopFinanceRepository finances) { this.finances = finances; }

    @Transactional(propagation = Propagation.MANDATORY)
    public void settleCod(UUID shopId, UUID shopOrderId, UUID collectionId, UUID actor, Instant at) {
        finances.settleCod(shopId, shopOrderId, collectionId, actor, at);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordRefund(UUID shopId, UUID shopOrderId, UUID refundId, long amount, UUID actor, Instant at) {
        finances.recordRefund(shopId, shopOrderId, refundId, amount, actor, at);
    }
}
