package com.fashioncommerce.fashioncommercebackend.commerce.returns;

import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.*;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnRepository.*;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import com.fashioncommerce.fashioncommercebackend.finance.FinancePostingService;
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
    private ReturnService service;
    private final UUID buyer=UUID.randomUUID(),shop=UUID.randomUUID(),order=UUID.randomUUID(),shopOrder=UUID.randomUUID(),item=UUID.randomUUID(),requestId=UUID.randomUUID(),actor=UUID.randomUUID(),payment=UUID.randomUUID();
    @BeforeEach void setUp(){reset(returns,notifications,finance);service=new ReturnService(returns,notifications,finance,new com.fashioncommerce.fashioncommercebackend.commerce.completion.ClaimWindowPolicy(""));
        lenient().when(returns.refund(any(),anyLong(),anyString(),any(),any(),any()))
            .thenReturn(new RefundResponse(UUID.randomUUID(),"REF-1",100_000,"MANUAL_COD","SUCCEEDED","BANK-1",actor,Instant.now()));}

    @Test void createsPartialReturnWithProratedRefund(){
        ReturnableOrder ro=new ReturnableOrder(shopOrder,order,shop,"SO-1","COMPLETED",Instant.now().minusSeconds(3600),buyer,"COD",7,payment,"PAID","COLLECTED");
        when(returns.returnableOrder(buyer,shopOrder)).thenReturn(Optional.of(ro));
        when(returns.returnableItems(eq(shopOrder),any())).thenReturn(List.of(new ReturnableItem(item,UUID.randomUUID(),UUID.randomUUID(),"Product","SKU",4,400_000,0,0)));
        when(returns.create(eq(ro),any(),argThat(rows->rows.size()==1&&rows.getFirst().refundMinor()==200_000))).thenReturn(requestId);
        when(returns.detailForBuyer(buyer,requestId)).thenReturn(Optional.of(response("REQUESTED",200_000)));
        var result=service.create(buyer,new CreateReturnRequest(shopOrder,"DAMAGED",null,List.of(),List.of(new ReturnItemRequest(item,2))));
        assertThat(result.requestedRefundMinor()).isEqualTo(200_000);
    }

    @Test void deliveredOrderInsideClaimWindowIsReturnable(){
        var ro=new ReturnableOrder(shopOrder,order,shop,"SO-1","DELIVERED",Instant.now().minusSeconds(3600),buyer,"COD",7,payment,"PAID","COLLECTED");
        assertThatCode(()->service.requireClaimWindow(ro)).doesNotThrowAnyException();
    }

    @Test void buyerConfirmedReceiptClosesTheClaimWindow(){
        // The repository reports no claim start once the buyer has confirmed receipt.
        var ro=new ReturnableOrder(shopOrder,order,shop,"SO-1","COMPLETED",null,buyer,"COD",7,payment,"PAID","COLLECTED");
        assertThatThrownBy(()->service.requireClaimWindow(ro)).isInstanceOfSatisfying(ApiException.class,
                ex->assertThat(ex.getCode()).isEqualTo("RETURN_NOT_ELIGIBLE"));
    }

    @Test void claimWindowCountsFromDeliveryNotFromCompletion(){
        var ro=new ReturnableOrder(shopOrder,order,shop,"SO-1","DELIVERED",Instant.now().minusSeconds(8*86_400),buyer,"COD",7,payment,"PAID","COLLECTED");
        assertThatThrownBy(()->service.requireClaimWindow(ro)).isInstanceOf(ApiException.class);
    }

    @Test void cumulativeReturnCannotExceedPurchasedQuantity(){
        var ro=new ReturnableOrder(shopOrder,order,shop,"SO-1","COMPLETED",Instant.now().minusSeconds(60),buyer,"COD",7,payment,"PAID","COLLECTED");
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

    private ReturnState state(String status,String cod){return new ReturnState(requestId,order,shopOrder,shop,buyer,status,0,"COD",payment,"PAID",cod);}
    private ReturnResponse response(String status,long amount){return new ReturnResponse(requestId,order,shopOrder,"SO-1",shop,buyer,"OTHER",null,List.of(),status,null,Instant.now(),null,null,null,null,List.of(),amount,null,List.of());}
}
