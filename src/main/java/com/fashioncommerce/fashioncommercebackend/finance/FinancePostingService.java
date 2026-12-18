package com.fashioncommerce.fashioncommercebackend.finance;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Internal transaction participant; never exposed as an authorization boundary.
 * This deployment only ships through sandbox carriers (MOCK, GHN_STAGING, MANUAL), so their settlements and
 * refunds are posted to the seller ledger like real ones; otherwise no shop could ever be paid out.
 */
@Service
public class FinancePostingService {
    private final ShopFinanceRepository finances;
    public FinancePostingService(ShopFinanceRepository finances) { this.finances = finances; }

    /**
     * Called only by the settlement release job, once per shop order. Refunds that succeeded before this
     * order reached the ledger (when sandbox refunds were not posted) are caught up here; each refund is
     * posted at most once.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void settleCod(UUID shopId, UUID shopOrderId, UUID collectionId, UUID actor, Instant at) {
        finances.settleCod(shopId, shopOrderId, collectionId, actor, at);
        for (ShopFinanceRepository.SucceededRefund refund : finances.succeededRefunds(shopOrderId)) {
            finances.recordRefund(shopId, shopOrderId, refund.id(), refund.amountMinor(), actor, refund.processedAt());
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordRefund(UUID shopId, UUID shopOrderId, UUID refundId, long amount, UUID actor, Instant at) {
        finances.recordRefund(shopId, shopOrderId, refundId, amount, actor, at);
    }
}
