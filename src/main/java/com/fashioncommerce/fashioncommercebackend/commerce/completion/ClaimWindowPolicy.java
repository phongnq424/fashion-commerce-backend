package com.fashioncommerce.fashioncommercebackend.commerce.completion;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * The buyer claim window (return/complaint period) counted from carrier-verified delivery.
 * It is applied ONCE, when the carrier confirms delivery, and stored as shop_orders.claim_deadline_at.
 * Returns, automatic order completion and seller settlement all read that stored deadline, so a seller is
 * never paid while the buyer can still claim, and a later change of the shop's return days cannot reopen
 * an order that was already closed or settled. The override exists only to shorten demos locally.
 */
@Component
public class ClaimWindowPolicy {
    private final Duration override;

    public ClaimWindowPolicy(@Value("${settlement.claim-window-override:}") String override) {
        this.override = override == null || override.isBlank() ? null : Duration.parse(override.strip());
        if (this.override != null && this.override.isNegative()) {
            throw new IllegalStateException("settlement.claim-window-override must not be negative");
        }
    }

    public Duration window(int shopReturnDays) {
        return override != null ? override : Duration.ofDays(Math.max(0, shopReturnDays));
    }

    /** Seconds to add in SQL, or null to use each shop's return_window_days. */
    public Long overrideSeconds() {
        return override == null ? null : override.toSeconds();
    }

    /**
     * SQL interval of the claim window, used once per shop order to fix its claim_deadline_at at delivery.
     * {@code returnDaysSql} is an SQL expression yielding the shop's return_window_days (may be null -> 7).
     */
    public String intervalSql(String returnDaysSql) {
        Long seconds = overrideSeconds();
        return seconds != null
                ? "make_interval(secs => " + seconds + ")"
                : "make_interval(days => coalesce(" + returnDaysSql + ",7))";
    }

    public boolean isOpen(Instant receivedAt, int shopReturnDays, Instant now) {
        return receivedAt != null && shopReturnDays > 0 && now.isBefore(receivedAt.plus(window(shopReturnDays)));
    }
}
