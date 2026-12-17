package com.fashioncommerce.fashioncommercebackend.finance;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Internal transaction participant; never exposed as an authorization boundary.
 * Sandbox shipments (MOCK, GHN_STAGING, MANUAL) are refused here as a last line of defence, so sandbox
 * events can never change a seller's real balance, whichever caller tries.
 */
@Service
public class FinancePostingService {
    private final ShopFinanceRepository finances;
    public FinancePostingService(ShopFinanceRepository finances) { this.finances = finances; }

    /** Called only by the settlement release job, once per shop order. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void settleCod(UUID shopId, UUID shopOrderId, UUID collectionId, UUID actor, Instant at) {
        if (finances.sandboxShopOrder(shopOrderId)) {
            throw new IllegalStateException("Sandbox shipments must not be posted to the seller ledger");
        }
        finances.settleCod(shopId, shopOrderId, collectionId, actor, at);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordRefund(UUID shopId, UUID shopOrderId, UUID refundId, long amount, UUID actor, Instant at) {
        if (finances.sandboxShopOrder(shopOrderId)) return;
        finances.recordRefund(shopId, shopOrderId, refundId, amount, actor, at);
    }
}
