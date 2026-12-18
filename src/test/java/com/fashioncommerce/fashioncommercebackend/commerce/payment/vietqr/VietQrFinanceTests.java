package com.fashioncommerce.fashioncommercebackend.commerce.payment.vietqr;

import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnRepository;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.RefundResponse;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountRepository;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankAccountResponse;
import org.junit.jupiter.api.*;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class VietQrFinanceTests {
    private final VietQrRepository payments=mock(VietQrRepository.class);
    private final ReturnRepository returns=mock(ReturnRepository.class);
    private final BankAccountRepository banks=mock(BankAccountRepository.class);
    private final UUID caseId=UUID.randomUUID(),buyer=UUID.randomUUID(),shop=UUID.randomUUID(),shopOrder=UUID.randomUUID(),payment=UUID.randomUUID(),returnId=UUID.randomUUID(),actor=UUID.randomUUID(),accountId=UUID.randomUUID();
    private final JwtAuthenticationToken auth=new JwtAuthenticationToken(Jwt.withTokenValue("test").header("alg","none").subject(actor.toString()).build(),List.of());
    private VietQrFinanceController controller;
    @BeforeEach void setUp() {
        controller=new VietQrFinanceController(payments,returns,banks);
        when(payments.resolve(eq(caseId),eq(actor),any())).thenReturn(true);
    }
    private VietQrRepository.RefundCase value(String reason,String status) {
        return new VietQrRepository.RefundCase(caseId,status,reason,159_000,payment,shopOrder,"RETURN_REFUND_REQUIRED".equals(reason)?returnId:null,shop,buyer,"SANDBOX");
    }
    private BankAccountResponse bank(String status) {
        return new BankAccountResponse(accountId,"USER",null,buyer,"MB","MB","00112233","BUYER",status,null,null,1,Instant.now(),null,List.of());
    }
    @Test void paymentReviewNeverMarksOrderPaid() {
        when(payments.refundCase(caseId,true)).thenReturn(Optional.of(value("AMOUNT_MISMATCH","OPEN")));
        controller.resolve(auth,caseId,new VietQrFinanceController.Resolution("Checked bank and refunded excess",null));
        verify(payments).resolve(eq(caseId),eq(actor),any());
        verify(payments,never()).markPaid(any()); verifyNoInteractions(returns,banks);
    }
    @Test void cancelledPaidOrderRequiresActualRefundReference() {
        when(payments.refundCase(caseId,true)).thenReturn(Optional.of(value("CANCELLED_PAID_ORDER","OPEN")));
        assertThatThrownBy(()->controller.resolve(auth,caseId,new VietQrFinanceController.Resolution("Checked cancellation",null))).hasMessageContaining("reference");
        verify(payments,never()).resolve(any(),any(),any());
    }
    @Test void unverifiedRefundAccountBlocksCompletion() {
        when(payments.refundCase(caseId,true)).thenReturn(Optional.of(value("CANCELLED_PAID_ORDER","OPEN")));
        when(banks.forUser(buyer)).thenReturn(Optional.of(bank("PENDING")));
        when(banks.lock(accountId)).thenReturn(Optional.of(bank("PENDING")));
        assertThatThrownBy(()->controller.resolve(auth,caseId,new VietQrFinanceController.Resolution("Checked cancellation","TEST-REF-1"))).hasMessageContaining("verified");
        verify(payments,never()).cancellationRefund(any(),any(),any(),any());
    }
    @Test void receivedQrReturnIsRefundedByPlatformAndNeverCreatesCodCollection() {
        when(payments.refundCase(caseId,true)).thenReturn(Optional.of(value("RETURN_REFUND_REQUIRED","OPEN")));
        when(banks.forUser(buyer)).thenReturn(Optional.of(bank("VERIFIED")));
        when(banks.lock(accountId)).thenReturn(Optional.of(bank("VERIFIED")));
        var state=new ReturnRepository.ReturnState(returnId,UUID.randomUUID(),shopOrder,shop,buyer,"RECEIVED",1,"VIETQR",payment,"PAID",null);
        when(returns.forShopUpdate(shop,returnId)).thenReturn(Optional.of(state));
        var refund=new RefundResponse(UUID.randomUUID(),"REF-1",159_000,"BANK_TRANSFER","SUCCEEDED","TEST-REF-1",actor,Instant.now());
        when(returns.refund(eq(state),eq(159_000L),eq("TEST-REF-1"),eq(actor),any(),any())).thenReturn(refund);
        controller.resolve(auth,caseId,new VietQrFinanceController.Resolution("Test refund recorded","TEST-REF-1"));
        verify(returns).attachRefundAccount(eq(refund.id()),any());
        verify(payments).resolve(eq(caseId),eq(actor),any());
        verify(payments,never()).cancellationRefund(any(),any(),any(),any());
    }
    @Test void closedCaseCannotRecordASecondRefund() {
        when(payments.refundCase(caseId,true)).thenReturn(Optional.of(value("CANCELLED_PAID_ORDER","RESOLVED")));
        assertThatThrownBy(()->controller.resolve(auth,caseId,new VietQrFinanceController.Resolution("Second completion attempt","TEST-REF-1"))).hasMessageContaining("resolved");
        verifyNoInteractions(returns,banks);
        verify(payments,never()).cancellationRefund(any(),any(),any(),any());
    }
}
