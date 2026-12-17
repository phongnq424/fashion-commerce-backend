package com.fashioncommerce.fashioncommercebackend.finance.bank;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class BankAccountDtos {
    private BankAccountDtos() { }

    /** Số tài khoản được bỏ khoảng trắng / dấu gạch; tên chủ tài khoản được bỏ dấu và viết hoa trước khi kiểm tra. */
    public record BankAccountRequest(
            @NotBlank @Size(max = 16) String bankCode,
            @NotBlank @Size(max = 40) String accountNumber,
            @NotBlank @Size(max = 100) String accountHolder) { }

    public record BankAccountDecisionRequest(@Min(0) long expectedVersion, @Size(max = 500) String note) { }

    /**
     * ownerName / expectedHolderNames chỉ có ở API của tài chính nền tảng (để đối chiếu khi xác minh).
     * status: PENDING (chờ xác minh) | VERIFIED | REJECTED.
     */
    public record BankAccountResponse(
            UUID id, String ownerType, UUID shopId, UUID userId,
            String bankCode, String bankName, String accountNumber, String accountHolder,
            String status, String reviewNote, Instant reviewedAt, long version, Instant updatedAt,
            String ownerName, List<String> expectedHolderNames) {
        public BankAccountResponse withReviewContext(String owner, List<String> expected) {
            return new BankAccountResponse(id, ownerType, shopId, userId, bankCode, bankName, accountNumber,
                    accountHolder, status, reviewNote, reviewedAt, version, updatedAt, owner, expected);
        }
        public boolean verified() { return "VERIFIED".equals(status); }
    }

    /** Ảnh chụp tài khoản nhận tiền, gắn vào lệnh rút tiền / phiếu hoàn tiền. */
    public record BankSnapshot(String bankCode, String accountNumber, String accountHolder) {
        public static BankSnapshot of(BankAccountResponse account) {
            return new BankSnapshot(account.bankCode(), account.accountNumber(), account.accountHolder());
        }
    }
}
