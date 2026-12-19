package com.fashioncommerce.fashioncommercebackend.finance;

import jakarta.validation.constraints.*;

import java.time.*;
import java.util.List;
import java.util.UUID;

public final class FinanceDtos {
    private FinanceDtos() { }

    public record FinanceSettingsResponse(UUID shopId, int platformFeeRateBp,
                                          long minimumPayoutMinor, long version, Instant updatedAt) { }
    public record UpdateFinanceSettingsRequest(@Min(0) @Max(5000) int platformFeeRateBp,
                                               @Positive long minimumPayoutMinor,
                                               @Min(0) long expectedVersion) { }
    public record FinanceAccountResponse(UUID shopId, String currency, long availableBalanceMinor,
                                         long pendingPayoutMinor, long paidOutMinor, long version,
                                         Instant updatedAt) { }
    public record FinanceEntryResponse(UUID id, String type, long amountMinor, long balanceAfterMinor,
                                       String currency, String referenceType, UUID referenceId,
                                       String description, Instant occurredAt) { }
    public record SettlementResponse(UUID id, UUID shopOrderId, UUID codCollectionId, String currency,
                                     long grossSalesMinor, long feeBaseMinor, int platformFeeRateBp,
                                     long platformFeeMinor, long refundedMinor, long feeReversedMinor,
                                     long netRevenueMinor, String status, Instant settledAt, long carrierFeeMinor) { }

    public record CreatePayoutRequest(@Positive long amountMinor, @Size(max = 500) String note) { }
    public record PayoutDecisionRequest(@Min(0) long expectedVersion,
                                        @NotBlank @Size(max = 500) String note) { }
    public record MarkPayoutPaidRequest(@Min(0) long expectedVersion,
                                       @NotBlank @Size(max = 160) String paymentReference,
                                       @Size(max = 500) String note,
                                       Instant paidAt) { }
    /** bankCode / bankName / accountNumber / accountHolder: tài khoản nhận tiền chụp lại lúc shop tạo yêu cầu. */
    public record PayoutResponse(UUID id, String payoutNumber, UUID shopId, long amountMinor,
                                 String currency, String status, String sellerNote, String decisionNote,
                                 UUID requestedBy, UUID reviewedBy, Instant reviewedAt,
                                 UUID paidBy, Instant paidAt, String paymentReference,
                                 long version, Instant createdAt, Instant updatedAt,
                                 String bankCode, String bankName, String accountNumber, String accountHolder) {
        public PayoutResponse(UUID id, String payoutNumber, UUID shopId, long amountMinor,
                              String currency, String status, String sellerNote, String decisionNote,
                              UUID requestedBy, UUID reviewedBy, Instant reviewedAt,
                              UUID paidBy, Instant paidAt, String paymentReference,
                              long version, Instant createdAt, Instant updatedAt) {
            this(id, payoutNumber, shopId, amountMinor, currency, status, sellerNote, decisionNote, requestedBy,
                    reviewedBy, reviewedAt, paidBy, paidAt, paymentReference, version, createdAt, updatedAt,
                    null, null, null, null);
        }
    }

    public record ReportPeriod(LocalDate from, LocalDate to, String timezone) { }
    public record OrderMetrics(long placed, long completed, long cancelled, long returned,
                               long averageCompletedOrderMinor) { }
    public record FinancialMetrics(long grossSalesMinor, long platformFeeMinor, long refundedMinor,
                                   long feeReversedMinor, long netRevenueMinor, long carrierFeeMinor) {
        public FinancialMetrics(long grossSalesMinor, long platformFeeMinor, long refundedMinor,
                                long feeReversedMinor, long netRevenueMinor) {
            this(grossSalesMinor, platformFeeMinor, refundedMinor, feeReversedMinor, netRevenueMinor, 0);
        }
    }
    public record DailySalesResponse(LocalDate date, long settledOrders, long grossSalesMinor,
                                     long platformFeeMinor, long refundedMinor, long netRevenueMinor, long carrierFeeMinor) {
        public DailySalesResponse(LocalDate date, long settledOrders, long grossSalesMinor,
                long platformFeeMinor, long refundedMinor, long netRevenueMinor) {
            this(date, settledOrders, grossSalesMinor, platformFeeMinor, refundedMinor, netRevenueMinor, 0);
        }
    }
    public record SalesReportResponse(UUID shopId, String currency, ReportPeriod period,
                                      OrderMetrics orders, FinancialMetrics finance,
                                      List<DailySalesResponse> daily) { }
    public record TopProductResponse(UUID productId, String productName, long quantitySold,
                                     long quantityReturned, long grossItemRevenueMinor,
                                     long refundedMinor, long netItemRevenueMinor) { }
    public record OrderStatusResponse(String status, long count) { }
    /** Platform finance view of one shop: balances, last 30 days and all-time figures, order counts by status. */
    public record AdminShopOverviewResponse(UUID shopId, String currency, FinanceAccountResponse account,
                                            ReportPeriod recentPeriod, OrderMetrics recentOrders,
                                            FinancialMetrics recentFinance, OrderMetrics lifetimeOrders,
                                            FinancialMetrics lifetimeFinance,
                                            List<OrderStatusResponse> orderStatuses) { }
}
