package com.fashioncommerce.fashioncommercebackend.commerce.returns;

import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.*;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnRepository.*;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import com.fashioncommerce.fashioncommercebackend.finance.FinancePostingService;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankAccountResponse;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankSnapshot;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReturnServiceTests {
    private final ReturnRepository returns=mock(ReturnRepository.class);
    private final NotificationRepository notifications=mock(NotificationRepository.class);
    private final FinancePostingService finance=mock(FinancePostingService.class);
    private final BankAccountRepository bankAccounts=mock(BankAccountRepository.class);
    private ReturnService service;
    private final UUID buyer=UUID.randomUUID(),shop=UUID.randomUUID(),order=UUID.randomUUID(),shopOrder=UUID.randomUUID(),item=UUID.randomUUID(),requestId=UUID.randomUUID(),actor=UUID.randomUUID(),payment=UUID.randomUUID();
    @BeforeEach void setUp(){reset(returns,notifications,finance,bankAccounts);service=new ReturnService(returns,notifications,finance,bankAccounts);
        lenient().when(bankAccounts.forUser(buyer)).thenReturn(Optional.of(account("VERIFIED")));
        lenient().when(returns.refund(any(),anyLong(),anyString(),any(),any(),any()))
            .thenReturn(new RefundResponse(UUID.randomUUID(),"REF-1",100_000,"MANUAL_COD","SUCCEEDED","BANK-1",actor,Instant.now()));}

    @Test void createsPartialReturnWithProratedRefund(){
        ReturnableOrder ro=new ReturnableOrder(shopOrder,order,shop,"SO-1","COMPLETED",Instant.now().plusSeconds(3600),buyer,"COD",payment,"PAID","COLLECTED");
        when(returns.returnableOrder(buyer,shopOrder)).thenReturn(Optional.of(ro));
        when(returns.returnableItems(eq(shopOrder),any())).thenReturn(List.of(new ReturnableItem(item,UUID.randomUUID(),UUID.randomUUID(),"Product","SKU",4,400_000,0,0)));
        when(returns.create(eq(ro),any(),argThat(rows->rows.size()==1&&rows.getFirst().refundMinor()==200_000))).thenReturn(requestId);
        when(returns.detailForBuyer(buyer,requestId)).thenReturn(Optional.of(response("REQUESTED",200_000)));
        var result=service.create(buyer,new CreateReturnRequest(shopOrder,"DAMAGED",null,List.of(),List.of(new ReturnItemRequest(item,2))));
        assertThat(result.requestedRefundMinor()).isEqualTo(200_000);
    }

    @Test void deliveredOrderBeforeItsStoredDeadlineIsReturnable(){
        var ro=new ReturnableOrder(shopOrder,order,shop,"SO-1","DELIVERED",Instant.now().plusSeconds(3600),buyer,"COD",payment,"PAID","COLLECTED");
        assertThatCode(()->service.requireClaimWindow(ro)).doesNotThrowAnyException();
    }

    @Test void buyerConfirmedReceiptClosesTheClaimWindow(){
        // The repository reports no deadline once the buyer has confirmed receipt.
        var ro=new ReturnableOrder(shopOrder,order,shop,"SO-1","COMPLETED",null,buyer,"COD",payment,"PAID","COLLECTED");
        assertThatThrownBy(()->service.requireClaimWindow(ro)).isInstanceOfSatisfying(ApiException.class,
                ex->assertThat(ex.getCode()).isEqualTo("RETURN_NOT_ELIGIBLE"));
    }

    @Test void passedStoredDeadlineClosesTheClaimWindow(){
        // e.g. the order was already settled; the shop raising its return days later does not reopen it.
        var ro=new ReturnableOrder(shopOrder,order,shop,"SO-1","COMPLETED",Instant.now().minusSeconds(1),buyer,"COD",payment,"PAID","COLLECTED");
        assertThatThrownBy(()->service.requireClaimWindow(ro)).isInstanceOfSatisfying(ApiException.class,
                ex->assertThat(ex.getCode()).isEqualTo("RETURN_NOT_ELIGIBLE"));
    }

    @Test void codReturnNeedsARefundBankAccount(){
        var ro=new ReturnableOrder(shopOrder,order,shop,"SO-1","COMPLETED",Instant.now().plusSeconds(3600),buyer,"COD",payment,"PAID","COLLECTED");
        when(returns.returnableOrder(buyer,shopOrder)).thenReturn(Optional.of(ro));
        when(bankAccounts.forUser(buyer)).thenReturn(Optional.empty());
        assertThatThrownBy(()->service.create(buyer,new CreateReturnRequest(shopOrder,"OTHER",null,null,List.of(new ReturnItemRequest(item,1)))))
            .isInstanceOfSatisfying(ApiException.class,e->assertThat(e.getCode()).isEqualTo("RETURN_REFUND_ACCOUNT_REQUIRED"));
        verify(returns,never()).create(any(),any(),any());
    }

    @Test void codRefundGoesOnlyToAVerifiedBuyerAccount(){
        ReturnState state=state("RECEIVED","RECONCILED");
        when(returns.forShopUpdate(shop,requestId)).thenReturn(Optional.of(state));
        when(returns.detailForShop(shop,requestId)).thenReturn(Optional.of(response("RECEIVED",100_000)));
        when(bankAccounts.forUser(buyer)).thenReturn(Optional.of(account("PENDING")));
        assertThatThrownBy(()->service.manualCodRefund(actor,shop,requestId,new ManualCodRefundRequest(100_000L,"BANK-1",null,null)))
            .isInstanceOfSatisfying(ApiException.class,e->assertThat(e.getCode()).isEqualTo("REFUND_BANK_ACCOUNT_NOT_VERIFIED"));
        verify(returns,never()).refund(any(),anyLong(),anyString(),any(),any(),any());
    }

    @Test void cumulativeReturnCannotExceedPurchasedQuantity(){
        var ro=new ReturnableOrder(shopOrder,order,shop,"SO-1","COMPLETED",Instant.now().plusSeconds(60),buyer,"COD",payment,"PAID","COLLECTED");
        when(returns.returnableOrder(buyer,shopOrder)).thenReturn(Optional.of(ro));
        when(returns.returnableItems(eq(shopOrder),any())).thenReturn(List.of(new ReturnableItem(item,UUID.randomUUID(),UUID.randomUUID(),"P","S",2,200_000,1,100_000)));
        assertThatThrownBy(()->service.create(buyer,new CreateReturnRequest(shopOrder,"OTHER",null,null,List.of(new ReturnItemRequest(item,2)))))
            .isInstanceOfSatisfying(ApiException.class,e->assertThat(e.getCode()).isEqualTo("RETURN_QUANTITY_EXCEEDED"));
    }

    @Test void receivingChangesStateBeforeRestocking(){
        ReturnState state=state("RETURNING","COLLECTED");
        when(returns.forShopUpdate(shop,requestId)).thenReturn(Optional.of(state));
        when(returns.detailForShop(shop,requestId)).thenReturn(Optional.of(response("RECEIVED",100_000)));
        service.receive(actor,shop,requestId,new ReceiveReturnRequest(null,"Checked"));
        var order=inOrder(returns);order.verify(returns).transition(eq(state),eq("RECEIVED"),eq(actor),eq("Checked"),any());order.verify(returns).restock(state,actor);
    }

    @Test void receivedQrReturnQueuesPlatformRefundInsteadOfHavingShopRefundCod(){
        var state=new ReturnState(requestId,order,shopOrder,shop,buyer,"RETURNING",1,"VIETQR",payment,"PAID",null);
        when(returns.forShopUpdate(shop,requestId)).thenReturn(Optional.of(state));
        when(returns.detailForShop(shop,requestId)).thenReturn(Optional.of(response("RECEIVED",100_000)));
        service.receive(actor,shop,requestId,new ReceiveReturnRequest(null,"Checked"));
        verify(returns).queueVietQrRefund(state,100_000);
        verify(returns,never()).refund(any(),anyLong(),any(),any(),any(),any());
        verifyNoInteractions(finance);
    }

    @Test void manualCodRefundRequiresCollectedCodAndExactAmount(){
        ReturnState state=state("RECEIVED","AWAITING_COLLECTION");
        when(returns.forShopUpdate(shop,requestId)).thenReturn(Optional.of(state));
        assertThatThrownBy(()->service.manualCodRefund(actor,shop,requestId,new ManualCodRefundRequest(100_000L,"BANK-1",null,null)))
            .isInstanceOfSatisfying(ApiException.class,e->assertThat(e.getCode()).isEqualTo("COD_REFUND_PAYMENT_NOT_COLLECTED"));
    }

    @Test void successfulManualCodRefundIsRecordedAndBuyerNotified(){
        ReturnState state=state("RECEIVED","RECONCILED");
        UUID refundId=UUID.randomUUID();
        when(returns.refund(any(),anyLong(),anyString(),any(),any(),any()))
                .thenReturn(new RefundResponse(refundId,"REF-1",100_000,"MANUAL_COD","SUCCEEDED","BANK-1",actor,Instant.now()));
        when(returns.forShopUpdate(shop,requestId)).thenReturn(Optional.of(state));
        when(returns.detailForShop(shop,requestId)).thenReturn(Optional.of(response("RECEIVED",100_000)))
                .thenReturn(Optional.of(response("REFUNDED",100_000)));
        service.manualCodRefund(actor,shop,requestId,new ManualCodRefundRequest(100_000L,"BANK-1",null,"Done"));
        verify(returns).refund(eq(state),eq(100_000L),eq("BANK-1"),eq(actor),any(),eq("Done"));
        verify(finance).recordRefund(eq(shop),eq(shopOrder),eq(refundId),eq(100_000L),eq(actor),any());
        verify(returns).attachRefundAccount(refundId,new BankSnapshot("VCB","0123456789","NGUYEN VAN A"));
        verify(notifications).create(eq(buyer),eq("COD_REFUND_COMPLETED"),anyString(),anyString(),anyMap());
    }

    @Test void repeatedManualCodRefundMustMatchRecordedFacts(){
        ReturnState state=state("REFUNDED","RECONCILED");
        RefundResponse refund=new RefundResponse(UUID.randomUUID(),"REF-1",100_000,"MANUAL_COD","SUCCEEDED","BANK-1",actor,Instant.now());
        ReturnResponse completed=new ReturnResponse(requestId,order,shopOrder,"SO-1",shop,buyer,"OTHER",null,List.of(),
                "REFUNDED",null,Instant.now(),null,Instant.now(),null,null,List.of(),100_000,refund,List.of());
        when(returns.forShopUpdate(shop,requestId)).thenReturn(Optional.of(state));
        when(returns.detailForShop(shop,requestId)).thenReturn(Optional.of(completed));

        assertThatThrownBy(()->service.manualCodRefund(actor,shop,requestId,
                new ManualCodRefundRequest(90_000L,"BANK-2",null,null)))
            .isInstanceOfSatisfying(ApiException.class,e->assertThat(e.getCode()).isEqualTo("RETURN_ALREADY_REFUNDED"));
        verify(returns,never()).refund(any(),anyLong(),anyString(),any(),any(),any());
    }

    private BankAccountResponse account(String status){return new BankAccountResponse(UUID.randomUUID(),"USER",null,buyer,"VCB","Vietcombank","0123456789","NGUYEN VAN A",status,null,null,1,Instant.now(),null,null);}
    private ReturnState state(String status,String cod){return new ReturnState(requestId,order,shopOrder,shop,buyer,status,0,"COD",payment,"PAID",cod);}
    private ReturnResponse response(String status,long amount){return new ReturnResponse(requestId,order,shopOrder,"SO-1",shop,buyer,"OTHER",null,List.of(),status,null,Instant.now(),null,null,null,null,List.of(),amount,null,List.of());}
}
