package com.fashioncommerce.fashioncommercebackend.commerce.payment.vietqr;

import com.fashioncommerce.fashioncommercebackend.commerce.repository.OrderRepository;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

@Service
public class VietQrPaymentService {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(VietQrPaymentService.class);
    private final VietQrRepository payments;
    private final OrderRepository orders;
    private final NotificationRepository notifications;
    private final VietQrProperties properties;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    public VietQrPaymentService(VietQrRepository payments,OrderRepository orders,NotificationRepository notifications,
            VietQrProperties properties,ObjectMapper json,PlatformTransactionManager transactionManager) {
        this.payments=payments;this.orders=orders;this.notifications=notifications;
        this.properties=properties;this.json=json;this.tx=new TransactionTemplate(transactionManager);
        this.tx.setTimeout(20);
    }
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'order.read_own', #buyerId)")
    public PaymentView view(UUID buyerId,UUID paymentId,boolean generateQr) {
        var request=owned(buyerId,paymentId);
        if("PENDING".equals(request.status()) && !request.expiresAt().isAfter(Instant.now())) {
            expire(paymentId);
            request=owned(buyerId,paymentId);
        }
        String image=properties.configured() && request.environment().equals(properties.environment().name())
                && pending(request)?SePayQr.imageUrl(request):null;
        return new PaymentView(request.id(),request.orderId(),request.status(),request.orderStatus(),request.amount(),"VND",
                request.expiresAt(),Instant.now(),image,request.bankCode(),request.bankAccount(),request.accountName(),
                request.content(),"SANDBOX".equals(request.environment()),payments.issue(paymentId).orElse(null),
                "CANCELLED".equals(request.orderStatus()) && payments.cancellationRefunded(paymentId));
    }
    public String receive(Transfer transfer) {
        if(transfer.eventId()==null || transfer.eventId().isBlank() || transfer.eventId().length()>160)
            throw new ApiException(HttpStatus.BAD_REQUEST,"VIETQR_EVENT_ID_REQUIRED","A stable bank transaction reference is required");
        return tx.execute(status -> apply(transfer));
    }
    private String apply(Transfer transfer) {
        var request=payments.match(transfer.orderCode(),transfer.content(),transfer.bankAccount()).orElse(null);
        if(request!=null) { payments.lockOrder(request.id()); request=payments.find(request.id()).orElseThrow(); }
        var event=payments.event(transfer.eventId(),request==null?null:request.id(),serialize(transfer),fingerprint(transfer));
        if(!MessageDigest.isEqual(event.hash().getBytes(StandardCharsets.US_ASCII),fingerprint(transfer).getBytes(StandardCharsets.US_ASCII)))
            throw new ApiException(HttpStatus.CONFLICT,"VIETQR_EVENT_CONFLICT","Bank transaction reference has conflicting data");
        if(!"RECEIVED".equals(event.status())) return event.id().toString();
        if(!"C".equals(transfer.type())) { payments.processed(event.id(),"OUTGOING_TRANSFER");return event.id().toString(); }
        String problem=problem(request,transfer,Instant.now());
        if(problem!=null) {
            if(request!=null && "PENDING".equals(request.status()) && "PENDING_PAYMENT".equals(request.orderStatus()) && !request.expiresAt().isAfter(Instant.now())) expireLocked(request);
            payments.review(event,request,problem,transfer.amount(),transfer.bankAccount(),transfer.eventId());
            return event.id().toString();
        }
        var reservations=orders.reservationsForUpdate(request.orderId());
        if(reservations.isEmpty() || reservations.stream().anyMatch(r -> !"RESERVED".equals(r.status()))
                || !orders.reservationsComplete(request.orderId(),reservations.size())) {
            payments.review(event,request,"INVENTORY_REVIEW",transfer.amount(),transfer.bankAccount(),transfer.eventId());
            return event.id().toString();
        }
        orders.commitReservedInventory(reservations,request.buyerId());
        payments.markPaid(request);
        payments.processed(event.id(),"PAID");
        notifications.create(request.buyerId(),"PAYMENT_PAID","Thanh toán thành công","Đơn hàng đã thanh toán, đang chờ shop xác nhận.",Map.of("orderId",request.orderId().toString()));
        for(var owner:payments.shopOwners(request.orderId())) notifications.create(owner.userId(),"ORDER_PAID","Có đơn hàng đã thanh toán",
                "Vui lòng kiểm tra và xác nhận đơn hàng.",Map.of("orderId",request.orderId().toString(),"shopOrderId",owner.shopOrderId().toString(),"shopId",owner.shopId().toString()));
        return event.id().toString();
    }
    String problem(VietQrRepository.Request request,Transfer transfer,Instant now) {
        if(request==null) return "UNMATCHED_TRANSFER";
        if(!request.environment().equals(transfer.environment())) return "ENVIRONMENT_MISMATCH";
        if(!request.bankAccount().equals(transfer.bankAccount())
                || !VietQrRepository.canonicalContent(request.bankCode()).equals(VietQrRepository.canonicalContent(transfer.gateway()))) return "ACCOUNT_MISMATCH";
        if(!request.code().equals(VietQrRepository.paymentCode(transfer.content()))
                || (transfer.orderCode()!=null && !transfer.orderCode().isBlank() && !request.code().equals(transfer.orderCode()))) return "CONTENT_MISMATCH";
        if(request.amount()!=transfer.amount()) return "AMOUNT_MISMATCH";
        if("PAID".equals(request.status())) return "EXTRA_PAYMENT";
        if(!"PENDING".equals(request.status()) || !"PENDING_PAYMENT".equals(request.orderStatus()) || !request.expiresAt().isAfter(now)) return "LATE_OR_CANCELLED_PAYMENT";
        return null;
    }
    @Scheduled(fixedDelayString="${payments.vietqr.expiry-poll-ms:15000}")
    public void expireDue() {
        for(UUID id:payments.duePayments(100)) {
            try { expire(id); }
            catch(RuntimeException ex) { LOG.error("Cannot expire VietQR payment {}",id,ex); }
        }
    }
    public void expire(UUID paymentId) {
        tx.executeWithoutResult(status -> {
            payments.lockOrder(paymentId);
            var request=payments.find(paymentId).orElseThrow();
            if("PENDING".equals(request.status()) && "PENDING_PAYMENT".equals(request.orderStatus()) && !request.expiresAt().isAfter(Instant.now())) expireLocked(request);
        });
    }
    private void expireLocked(VietQrRepository.Request request) {
        orders.releaseInventoryForCancellation(orders.reservationsForUpdate(request.orderId()),request.buyerId());
        orders.cancelOrder(request.orderId(),request.buyerId(),"PENDING_PAYMENT","VietQR payment window expired");
        payments.markExpired(request.id());
        notifications.create(request.buyerId(),"PAYMENT_EXPIRED","Đã hết thời gian thanh toán","Đơn đã hủy và hàng đã được trả lại kho. Vui lòng đặt đơn mới.",Map.of("orderId",request.orderId().toString()));
    }
    private VietQrRepository.Request owned(UUID buyer,UUID payment) {
        return payments.find(payment).filter(r->r.buyerId().equals(buyer)).orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"PAYMENT_NOT_FOUND","Payment not found"));
    }
    private static boolean pending(VietQrRepository.Request r) { return "PENDING".equals(r.status())&&"PENDING_PAYMENT".equals(r.orderStatus())&&r.expiresAt().isAfter(Instant.now()); }
    private String serialize(Object value) { try{return json.writeValueAsString(value);}catch(Exception ex){throw new IllegalStateException("Cannot serialize bank transfer",ex);} }
    private String fingerprint(Transfer t) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(serialize(List.of(t.bankAccount(),t.amount(),t.type(),t.orderCode()==null?"":t.orderCode(),VietQrRepository.canonicalContent(t.content()),t.environment(),VietQrRepository.canonicalContent(t.gateway()))).getBytes(StandardCharsets.UTF_8)));}
        catch(Exception ex){throw new IllegalStateException("Cannot fingerprint bank transfer",ex);}
    }
    public record Transfer(String eventId,String orderCode,String bankAccount,long amount,String type,String content,String environment,String gateway) { }
    public record PaymentView(UUID paymentId,UUID orderId,String status,String orderStatus,long amountMinor,String currency,
            Instant expiresAt,Instant serverTime,String qrImageUrl,String bankCode,String bankAccount,String accountName,
            String content,boolean sandbox,String issue,boolean cancellationRefunded) { }
}
