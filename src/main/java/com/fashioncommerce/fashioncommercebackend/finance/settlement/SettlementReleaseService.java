package com.fashioncommerce.fashioncommercebackend.finance.settlement;

import com.fashioncommerce.fashioncommercebackend.commerce.completion.OrderCompletionService;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.finance.FinancePostingService;
import com.fashioncommerce.fashioncommercebackend.finance.settlement.SettlementRepository.Candidate;
import com.fashioncommerce.fashioncommercebackend.finance.settlement.SettlementRepository.ReleaseResponse;
import com.fashioncommerce.fashioncommercebackend.finance.settlement.SettlementRepository.SimulatedRelease;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Seller settlement, decided only by the system. A COD shop order is released exactly once when:
 * the carrier delivered it, the carrier-collected COD was reconciled by platform finance, the order is
 * COMPLETED (buyer confirmed receipt or the claim window ended), and no return or shipping dispute is open.
 * This demo only ships through sandbox carriers, so a release credits the seller ledger (sale minus platform
 * fee); releases recorded earlier as simulations are credited by the same job.
 */
@Service
public class SettlementReleaseService {
    private static final Logger log = LoggerFactory.getLogger(SettlementReleaseService.class);
    private static final String LEDGER = "LEDGER";
    private final SettlementRepository settlements;
    private final OrderCompletionService completion;
    private final FinancePostingService finance;
    private final NotificationRepository notifications;
    private final TransactionTemplate transactions;

    public SettlementReleaseService(SettlementRepository settlements, OrderCompletionService completion,
                                    FinancePostingService finance, NotificationRepository notifications,
                                    PlatformTransactionManager transactionManager) {
        this.settlements = settlements;
        this.completion = completion;
        this.finance = finance;
        this.notifications = notifications;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelayString = "${settlement.release-poll-ms:60000}",
            initialDelayString = "${settlement.release-poll-ms:60000}")
    public void scheduledRun() {
        try {
            RunResult result = runOnce();
            if (result.completedOrders() + result.released() + result.creditedSimulated() > 0) {
                log.info("Settlement job: {} orders completed, {} settlements released, {} earlier releases credited",
                        result.completedOrders(), result.released(), result.creditedSimulated());
            }
        } catch (RuntimeException ex) {
            log.warn("Settlement job failed: {}", ex.getClass().getSimpleName());
        }
    }

    /** Finance may trigger the same system evaluation on demand; it cannot choose what gets released. */
    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.cod.reconcile')")
    public RunResult runNow() {
        return runOnce();
    }

    public RunResult runOnce() {
        int completed = completion.completeExpired();
        int released = 0;
        for (Candidate candidate : settlements.candidates(200)) {
            if (inTransaction(candidate.shopOrderId(), () -> release(candidate.shopOrderId()))) released++;
        }
        int posted = 0;
        for (SimulatedRelease simulated : settlements.simulatedReleases(200)) {
            if (inTransaction(simulated.shopOrderId(), () -> postSimulated(simulated))) posted++;
        }
        return new RunResult(completed, released, posted);
    }

    /** Re-checks every condition under a row lock; the unique release row makes a second release impossible. */
    boolean release(UUID shopOrderId) {
        Candidate locked = settlements.lockEligible(shopOrderId).orElse(null);
        if (locked == null) return false;
        if (!settlements.insertRelease(locked, LEDGER)) return false;
        finance.settleCod(locked.shopId(), locked.shopOrderId(), locked.codCollectionId(), null, Instant.now());
        notifyCredited(locked.shopId(), locked.shopOrderId());
        return true;
    }

    /**
     * Credits a release made back when sandbox settlements were simulated only. The guarded flip to LEDGER
     * makes this happen once; settleCod itself is a no-op for an order the ledger already settled.
     */
    boolean postSimulated(SimulatedRelease simulated) {
        if (!settlements.markPosted(simulated.shopOrderId())) return false;
        finance.settleCod(simulated.shopId(), simulated.shopOrderId(), simulated.codCollectionId(), null, Instant.now());
        notifyCredited(simulated.shopId(), simulated.shopOrderId());
        return true;
    }

    /** One order failing (e.g. inconsistent data) must not stop every other shop from being paid. */
    private boolean inTransaction(UUID shopOrderId, java.util.function.BooleanSupplier work) {
        try {
            return Boolean.TRUE.equals(transactions.execute(status -> work.getAsBoolean()));
        } catch (RuntimeException ex) {
            log.warn("Settlement of shop order {} failed: {}", shopOrderId, ex.getMessage());
            return false;
        }
    }

    private void notifyCredited(UUID shopId, UUID shopOrderId) {
        settlements.shopOwner(shopId).ifPresent(owner -> notifications.create(owner,
                "SETTLEMENT_RELEASED", "Đã giải ngân đơn hàng",
                "Doanh thu đơn hàng (sau phí sàn) đã được cộng vào số dư khả dụng của shop.",
                Map.of("shopId", shopId.toString(), "shopOrderId", shopOrderId.toString(), "ledgerMode", LEDGER)));
    }

    @PreAuthorize("@platformAuthorization.hasPermission(authentication, 'platform.settlement.read') "
            + "or @platformAuthorization.hasPermission(authentication, 'platform.cod.reconcile')")
    public SliceResponse<ReleaseResponse> adminReleases(UUID shopId, int limit, int offset) {
        page(limit, offset);
        return slice(settlements.releases(shopId, limit + 1, offset), limit, offset);
    }

    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.cod.read')")
    public SliceResponse<ReleaseResponse> shopReleases(UUID shopId, int limit, int offset) {
        page(limit, offset);
        return slice(settlements.releases(shopId, limit + 1, offset), limit, offset);
    }

    private static void page(int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) throw new ApiException(HttpStatus.BAD_REQUEST,
                "PAGINATION_INVALID", "Limit must be 1-100 and offset must be non-negative");
    }

    private static SliceResponse<ReleaseResponse> slice(List<ReleaseResponse> rows, int limit, int offset) {
        boolean more = rows.size() > limit;
        return new SliceResponse<>(more ? rows.subList(0, limit) : rows, limit, offset, more);
    }

    public record RunResult(int completedOrders, int released, int creditedSimulated) { }
}
