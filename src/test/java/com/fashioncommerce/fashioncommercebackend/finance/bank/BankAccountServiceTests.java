package com.fashioncommerce.fashioncommercebackend.finance.bank;

import com.fashioncommerce.fashioncommercebackend.common.audit.AuditLogRepository;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankAccountDecisionRequest;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankAccountRequest;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankAccountResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BankAccountServiceTests {
    private final BankAccountRepository accounts = mock(BankAccountRepository.class);
    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private final BankAccountService service = new BankAccountService(accounts, mock(AuditLogRepository.class), notifications);
    private final UUID shopId = UUID.randomUUID(), actor = UUID.randomUUID(), owner = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(accounts.shopExists(shopId)).thenReturn(true);
        when(accounts.shopOwner(shopId)).thenReturn(Optional.of(owner));
    }

    @Test
    void holderNameIsWrittenTheWayBanksPrintIt() {
        assertThat(BankAccountService.holderKey("  Nguyễn Văn   Đức ")).isEqualTo("NGUYEN VAN DUC");
        var normalized = BankAccountService.normalize(new BankAccountRequest("vcb", "0123 4567-89", "trần thị bé"));
        assertThat(normalized).isEqualTo(new BankAccountService.Normalized("VCB", "0123456789", "TRAN THI BE"));
    }

    @Test
    void invalidFormatsAreRejectedWithSpecificCodes() {
        assertCode(new BankAccountRequest("XYZ", "0123456789", "NGUYEN VAN A"), "BANK_CODE_INVALID");
        assertCode(new BankAccountRequest("VCB", "12345", "NGUYEN VAN A"), "BANK_ACCOUNT_NUMBER_INVALID");
        assertCode(new BankAccountRequest("VCB", "12345678901234567890", "NGUYEN VAN A"), "BANK_ACCOUNT_NUMBER_INVALID");
        assertCode(new BankAccountRequest("VCB", "0123456789", "NGUYEN VAN A2"), "BANK_ACCOUNT_HOLDER_INVALID");
    }

    @Test
    void shopAccountHolderMustMatchTheApprovedIdentity() {
        when(accounts.approvedShopNames(shopId)).thenReturn(List.of("Nguyễn Văn An"));

        assertThatThrownBy(() -> service.saveShopAccount(actor, shopId,
                new BankAccountRequest("VCB", "0123456789", "LE VAN BINH")))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("BANK_ACCOUNT_HOLDER_MISMATCH"));
        verify(accounts, never()).saveForShop(any(), any(), any(), any(), any());

        when(accounts.forShop(shopId)).thenReturn(Optional.empty()).thenReturn(Optional.of(account("PENDING", 0)));
        service.saveShopAccount(actor, shopId, new BankAccountRequest("VCB", "0123456789", "nguyen van an"));
        verify(accounts).saveForShop(shopId, "VCB", "0123456789", "NGUYEN VAN AN", actor);
    }

    @Test
    void resubmittingTheSameVerifiedAccountKeepsItVerified() {
        when(accounts.approvedShopNames(shopId)).thenReturn(List.of());
        when(accounts.forShop(shopId)).thenReturn(Optional.of(account("VERIFIED", 2)));

        assertThat(service.saveShopAccount(actor, shopId,
                new BankAccountRequest("VCB", "0123456789", "NGUYEN VAN AN")).status()).isEqualTo("VERIFIED");
        verify(accounts, never()).saveForShop(any(), any(), any(), any(), any());
    }

    @Test
    void verificationNeedsThePendingVersionAndNotifiesTheShopOwner() {
        UUID id = UUID.randomUUID();
        when(accounts.lock(id)).thenReturn(Optional.of(account("PENDING", 3)));

        assertThatThrownBy(() -> service.verify(actor, id, new BankAccountDecisionRequest(2, null)))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getCode()).isEqualTo("VERSION_CONFLICT"));

        when(accounts.decide(eq(id), eq(3L), eq("VERIFIED"), eq(actor), any(), any())).thenReturn(true);
        when(accounts.byId(id)).thenReturn(Optional.of(account("VERIFIED", 4)));
        assertThat(service.verify(actor, id, new BankAccountDecisionRequest(3, null)).status()).isEqualTo("VERIFIED");
        verify(notifications).create(eq(owner), eq("BANK_ACCOUNT_VERIFIED"), anyString(), anyString(), anyMap());
    }

    @Test
    void rejectionRequiresAReason() {
        assertThatThrownBy(() -> service.reject(actor, UUID.randomUUID(), new BankAccountDecisionRequest(0, " ")))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("BANK_ACCOUNT_REJECT_NOTE_REQUIRED"));
    }

    private void assertCode(BankAccountRequest request, String code) {
        assertThatThrownBy(() -> BankAccountService.normalize(request))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getCode()).isEqualTo(code));
    }

    private BankAccountResponse account(String status, long version) {
        return new BankAccountResponse(UUID.randomUUID(), "SHOP", shopId, null, "VCB", "Vietcombank", "0123456789",
                "NGUYEN VAN AN", status, null, null, version, Instant.now(), "Shop", null);
    }
}
