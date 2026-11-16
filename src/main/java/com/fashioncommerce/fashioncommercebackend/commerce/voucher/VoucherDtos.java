package com.fashioncommerce.fashioncommercebackend.commerce.voucher;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class VoucherDtos {
    private VoucherDtos() {
    }

    public enum AppliesTo { ORDER, SHIPPING }
    public enum DiscountType { PERCENT, FIXED }

    public record CreateVoucherRequest(
            @NotBlank @Size(max = 60) @Pattern(regexp = "[A-Za-z0-9_-]+") String code,
            @NotBlank @Size(max = 160) String name,
            @Size(max = 500) String description,
            @NotNull AppliesTo appliesTo,
            @NotNull DiscountType discountType,
            @Min(1) Integer discountRateBp,
            @Positive Long discountAmountMinor,
            @Positive Long maxDiscountMinor,
            @NotNull @Min(0) Long minSpendMinor,
            @NotNull @Positive Integer usageLimit,
            @NotNull @Positive Integer perUserLimit,
            @NotNull Instant startsAt,
            @NotNull Instant endsAt,
            boolean active) {
    }

    public record UpdateVoucherRequest(
            @NotNull @Min(0) Long expectedVersion,
            @NotBlank @Size(max = 160) String name,
            @Size(max = 500) String description,
            @NotNull AppliesTo appliesTo,
            @NotNull DiscountType discountType,
            @Min(1) Integer discountRateBp,
            @Positive Long discountAmountMinor,
            @Positive Long maxDiscountMinor,
            @NotNull @Min(0) Long minSpendMinor,
            @NotNull @Positive Integer usageLimit,
            @NotNull @Positive Integer perUserLimit,
            @NotNull Instant startsAt,
            @NotNull Instant endsAt) {
    }

    public record ChangeVoucherStatusRequest(
            @NotNull @Min(0) Long expectedVersion,
            @Size(max = 500) String note) {
    }

    public record VoucherResponse(
            UUID id,
            UUID shopId,
            String code,
            String name,
            String description,
            AppliesTo appliesTo,
            DiscountType discountType,
            Integer discountRateBp,
            Long discountAmountMinor,
            Long maxDiscountMinor,
            long minSpendMinor,
            int usageLimit,
            int usedCount,
            int perUserLimit,
            Instant startsAt,
            Instant endsAt,
            boolean active,
            long version,
            Instant createdAt,
            Instant updatedAt) {
    }

    public record AvailableVoucherResponse(
            UUID id,
            UUID shopId,
            String code,
            String name,
            String description,
            AppliesTo appliesTo,
            DiscountType discountType,
            Integer discountRateBp,
            Long discountAmountMinor,
            Long maxDiscountMinor,
            long minSpendMinor,
            int remainingUses,
            int remainingUsesForBuyer,
            long estimatedDiscountMinor,
            Instant startsAt,
            Instant endsAt) {
    }
}
