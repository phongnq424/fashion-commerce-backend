package com.fashioncommerce.fashioncommercebackend.commerce.returns;

import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.CreateReturnRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.DecideReturnRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.DispatchReturnRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.ManualCodRefundRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.ReceiveReturnRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.ReturnDecision;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.ReturnItemRequest;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.ReturnResponse;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnDtos.ReturnSummaryResponse;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnRepository.NewReturnItem;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnRepository.ReturnState;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnRepository.ReturnableItem;
import com.fashioncommerce.fashioncommercebackend.commerce.returns.ReturnRepository.ReturnableOrder;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.finance.FinancePostingService;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankAccountResponse;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountDtos.BankSnapshot;
import com.fashioncommerce.fashioncommercebackend.finance.bank.BankAccountRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class ReturnService {
    private static final Set<String> COLLECTED_COD_STATUSES = Set.of("COLLECTED", "RECONCILED");

    private final ReturnRepository returns;
    private final NotificationRepository notifications;
    private final FinancePostingService finance;

    private final BankAccountRepository bankAccounts;

    public ReturnService(ReturnRepository returns, NotificationRepository notifications,
                         FinancePostingService finance, BankAccountRepository bankAccounts) {
        this.returns = returns;
        this.notifications = notifications;
        this.finance = finance;
        this.bankAccounts = bankAccounts;
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'return.request_own', #buyerId)")
    public ReturnResponse create(UUID buyerId, CreateReturnRequest request) {
        String evidencePrefix = "cld:private:fashion-commerce/private/returns/" + buyerId + "/"
                + request.shopOrderId() + "/";
        if (request.evidenceKeys() != null && request.evidenceKeys().stream().anyMatch(key ->
                !key.startsWith(evidencePrefix) || !key.matches("cld:private:[a-zA-Z0-9_./-]+\\.(jpg|png)"))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "RETURN_EVIDENCE_INVALID",
                    "Upload private evidence for this shop order");
        }
        ReturnableOrder order = returns.returnableOrder(buyerId, request.shopOrderId())
                .orElseThrow(ReturnService::notEligible);
        requireClaimWindow(order);
        // Đơn COD được hoàn tiền bằng chuyển khoản tay -> người mua phải khai tài khoản nhận tiền trước.
        if (Set.of("COD","VIETQR").contains(order.paymentMethod()) && bankAccounts.forUser(buyerId)
                .filter(account -> !"REJECTED".equals(account.status())).isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "RETURN_REFUND_ACCOUNT_REQUIRED",
                    "Add a bank account to receive the refund before requesting a return");
        }

        Map<UUID, Integer> requestedQuantities = new LinkedHashMap<>();
        for (ReturnItemRequest item : request.items()) {
            if (requestedQuantities.putIfAbsent(item.orderItemId(), item.quantity()) != null) {
                throw badRequest("RETURN_ITEM_DUPLICATED", "Duplicate return item");
            }
        }

        List<ReturnableItem> returnableItems = returns.returnableItems(order.shopOrderId(), requestedQuantities.keySet());
        if (returnableItems.size() != requestedQuantities.size()) {
            throw badRequest("RETURN_ITEM_INVALID", "One or more items do not belong to the shop order");
        }

        List<NewReturnItem> items = new ArrayList<>();
        for (ReturnableItem item : returnableItems) {
            int quantity = requestedQuantities.get(item.id());
            int remaining = item.purchased() - item.returned();
            if (quantity > remaining) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "RETURN_QUANTITY_EXCEEDED",
                        "Return quantity exceeds remaining purchased quantity");
            }
            long refund = quantity == remaining
                    ? item.lineTotal() - item.returnedRefund()
                    : Math.multiplyExact(item.lineTotal(), quantity) / item.purchased();
            items.add(new NewReturnItem(item.id(), quantity, refund));
        }

        UUID returnId = returns.create(order, request, items);
        notifications.create(returns.shopOwner(order.shopId()), "RETURN_REQUESTED", "Có yêu cầu trả hàng mới",
                "Buyer đã gửi một yêu cầu trả hàng cần shop xem xét.",
                Map.of("returnId", returnId.toString(), "shopId", order.shopId().toString(), "status", "REQUESTED"));
        return buyerDetail(buyerId, returnId);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'return.request_own', #buyerId)")
    public SliceResponse<ReturnSummaryResponse> buyerList(UUID buyerId, int limit, int offset) {
        validatePage(limit, offset);
        List<ReturnSummaryResponse> rows = returns.buyerSummaries(buyerId, limit + 1, offset);
        return slice(rows, limit, offset);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'return.request_own', #buyerId)")
    public ReturnResponse buyerDetail(UUID buyerId, UUID returnId) {
        return returns.detailForBuyer(buyerId, returnId).orElseThrow(ReturnService::notFound);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'return.request_own', #buyerId)")
    public ReturnResponse cancel(UUID buyerId, UUID returnId) {
        ReturnState state = returns.forBuyerUpdate(buyerId, returnId).orElseThrow(ReturnService::notFound);
        if ("CANCELLED".equals(state.status())) {
            return buyerDetail(buyerId, returnId);
        }
        requireStatus(state, "REQUESTED", "RETURN_NOT_CANCELLABLE");
        returns.transition(state, "CANCELLED", buyerId, "Cancelled by buyer", Instant.now());
        notifications.create(returns.shopOwner(state.shopId()), "RETURN_CANCELLED", "Yêu cầu trả hàng đã hủy",
                "Buyer đã hủy yêu cầu trả hàng.", Map.of("returnId", returnId.toString(), "shopId", state.shopId().toString(), "status", "CANCELLED"));
        return buyerDetail(buyerId, returnId);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'return.request_own', #buyerId)")
    public ReturnResponse dispatch(UUID buyerId, UUID returnId, DispatchReturnRequest request) {
        ReturnState state = returns.forBuyerUpdate(buyerId, returnId).orElseThrow(ReturnService::notFound);
        if ("RETURNING".equals(state.status())) {
            ReturnResponse existing = buyerDetail(buyerId, returnId);
            boolean sameCarrier = request.carrierCode().strip().toUpperCase(Locale.ROOT)
                    .equals(existing.carrierCode());
            boolean sameTracking = request.trackingNumber().strip().equals(existing.trackingNumber());
            if (sameCarrier && sameTracking) {
                return existing;
            }
            throw conflict("RETURN_ALREADY_DISPATCHED", "Return was already dispatched with different tracking");
        }
        requireStatus(state, "APPROVED", "RETURN_NOT_DISPATCHABLE");

        ReturnResponse detail = buyerDetail(buyerId, returnId);
        Instant shippedAt = eventTime(request.shippedAt(), detail.createdAt());
        returns.dispatch(state, request, buyerId, shippedAt);
        notifications.create(returns.shopOwner(state.shopId()), "RETURN_DISPATCHED", "Hàng trả đang được gửi",
                "Buyer đã bàn giao hàng trả cho đơn vị vận chuyển.",
                Map.of("returnId", returnId.toString(), "shopId", state.shopId().toString(), "status", "RETURNING"));
        return buyerDetail(buyerId, returnId);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.returns.respond') or "
            + "@shopAuthorization.hasPermission(authentication, #shopId, 'shop.refunds.manage')")
    public SliceResponse<ReturnSummaryResponse> shopList(UUID shopId, int limit, int offset) {
        validatePage(limit, offset);
        List<ReturnSummaryResponse> rows = returns.shopSummaries(shopId, limit + 1, offset);
        return slice(rows, limit, offset);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.returns.respond') or "
            + "@shopAuthorization.hasPermission(authentication, #shopId, 'shop.refunds.manage')")
    public ReturnResponse shopDetail(UUID shopId, UUID returnId) {
        return returns.detailForShop(shopId, returnId).orElseThrow(ReturnService::notFound);
    }

    /** Tài khoản người mua khai để nhận hoàn tiền COD (kèm trạng thái xác minh), cho shop chuyển khoản. */
    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.refunds.manage')")
    public BankAccountResponse refundAccount(UUID shopId, UUID returnId) {
        ReturnResponse detail = returns.detailForShop(shopId, returnId).orElseThrow(ReturnService::notFound);
        return bankAccounts.forUser(detail.buyerId()).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                "BANK_ACCOUNT_NOT_FOUND", "The buyer has not added a refund bank account"));
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.returns.respond')")
    public ReturnResponse decide(UUID actorId, UUID shopId, UUID returnId, DecideReturnRequest request) {
        ReturnState state = returns.forShopUpdate(shopId, returnId).orElseThrow(ReturnService::notFound);
        requireStatus(state, "REQUESTED", "RETURN_NOT_DECIDABLE");
        String targetStatus = request.decision() == ReturnDecision.APPROVE ? "APPROVED" : "REJECTED";
        returns.transition(state, targetStatus, actorId, request.note(), Instant.now());
        notifications.create(state.buyerId(), "RETURN_" + targetStatus,
                "Yêu cầu trả hàng " + ("APPROVED".equals(targetStatus) ? "đã được duyệt" : "bị từ chối"),
                request.note() == null ? "Trạng thái yêu cầu trả hàng đã thay đổi." : request.note(),
                Map.of("returnId", returnId.toString(), "status", targetStatus));
        return shopDetail(shopId, returnId);
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.returns.respond')")
    public ReturnResponse receive(UUID actorId, UUID shopId, UUID returnId, ReceiveReturnRequest request) {
        ReturnState state = returns.forShopUpdate(shopId, returnId).orElseThrow(ReturnService::notFound);
        if (Set.of("RECEIVED", "REFUNDED").contains(state.status())) {
            return shopDetail(shopId, returnId);
        }
        if (!Set.of("APPROVED", "RETURNING").contains(state.status())) {
            throw conflict("RETURN_NOT_RECEIVABLE", "Return is not ready to receive");
        }

        ReturnResponse detail = shopDetail(shopId, returnId);
        Instant lowerBound = detail.dispatchedAt() == null ? detail.createdAt() : detail.dispatchedAt();
        Instant receivedAt = eventTime(request.receivedAt(), lowerBound);
        // Include this request in the full-return query. Transaction rollback protects both state and inventory.
        returns.transition(state, "RECEIVED", actorId, request.note(), receivedAt);
        returns.restock(state, actorId);
        returns.queueVietQrRefund(state,detail.requestedRefundMinor());
        notifications.create(state.buyerId(), "RETURN_RECEIVED", "Shop đã nhận hàng trả",
                "Shop đã nhận và kiểm tra hàng trả.",
                Map.of("returnId", returnId.toString(), "status", "RECEIVED"));
        return shopDetail(shopId, returnId);
    }

    @Transactional
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.refunds.manage')")
    public ReturnResponse manualCodRefund(UUID actorId, UUID shopId, UUID returnId,
            ManualCodRefundRequest request) {
        ReturnState state = returns.forShopUpdate(shopId, returnId).orElseThrow(ReturnService::notFound);
        if ("REFUNDED".equals(state.status())) {
            ReturnResponse completed = shopDetail(shopId, returnId);
            boolean sameAmount = completed.refund() != null
                    && completed.refund().amountMinor() == request.amountMinor();
            boolean sameReference = completed.refund() != null
                    && request.reference().strip().equals(completed.refund().reference());
            if (sameAmount && sameReference) {
                return completed;
            }
            throw conflict("RETURN_ALREADY_REFUNDED", "Return was already refunded with different facts");
        }
        requireStatus(state, "RECEIVED", "RETURN_NOT_REFUNDABLE");
        if (!"COD".equals(state.paymentMethod()) || !COLLECTED_COD_STATUSES.contains(state.codStatus())) {
            throw conflict("COD_REFUND_PAYMENT_NOT_COLLECTED", "COD payment must be collected before refund");
        }

        ReturnResponse detail = shopDetail(shopId, returnId);
        if (request.amountMinor() != detail.requestedRefundMinor()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "REFUND_AMOUNT_MISMATCH",
                    "Refund amount must equal approved returned item amount");
        }
        // Chỉ chuyển khoản hoàn tiền vào tài khoản người mua đã được tài chính nền tảng xác minh.
        BankAccountResponse account = bankAccounts.forUser(state.buyerId()).filter(BankAccountResponse::verified)
                .orElseThrow(() -> conflict("REFUND_BANK_ACCOUNT_NOT_VERIFIED",
                        "The buyer's refund bank account is missing or not verified yet"));
        Instant processedAt = eventTime(request.processedAt(), detail.receivedAt());
        var refund = returns.refund(state, request.amountMinor(), request.reference(), actorId, processedAt, request.note());
        returns.attachRefundAccount(refund.id(), BankSnapshot.of(account));
        finance.recordRefund(shopId, state.shopOrderId(), refund.id(), request.amountMinor(), actorId, processedAt);
        notifications.create(state.buyerId(), "COD_REFUND_COMPLETED", "Đã hoàn tiền COD",
                "Shop đã ghi nhận hoàn tiền COD thành công.",
                Map.of("returnId", returnId.toString(), "amountMinor", request.amountMinor()));
        return shopDetail(shopId, returnId);
    }

    private static <T> SliceResponse<T> slice(List<T> rows, int limit, int offset) {
        boolean hasMore = rows.size() > limit;
        return new SliceResponse<>(hasMore ? rows.subList(0, limit) : rows, limit, offset, hasMore);
    }

    private static Instant eventTime(Instant value, Instant lowerBound) {
        Instant now = Instant.now();
        Instant eventTime = value == null ? now : value;
        if (eventTime.isAfter(now.plusSeconds(300))) {
            throw badRequest("RETURN_EVENT_TIME_INVALID", "Event time cannot be in the future");
        }
        if (lowerBound != null && eventTime.isBefore(lowerBound)) {
            throw badRequest("RETURN_EVENT_TIME_INVALID", "Event time cannot precede the previous return event");
        }
        return eventTime;
    }

    private static void requireStatus(ReturnState state, String expected, String code) {
        if (!expected.equals(state.status())) {
            throw conflict(code, "Return cannot be changed from status " + state.status());
        }
    }

    private static void validatePage(int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) {
            throw badRequest("PAGINATION_INVALID", "Invalid pagination");
        }
    }

    /** Shared with return evidence uploads: delivered, not confirmed by the buyer, inside the claim window. */
    public void requireClaimWindow(ReturnableOrder order) {
        if (!Set.of("DELIVERED", "COMPLETED", "RETURNED").contains(order.status())
                || order.claimDeadlineAt() == null || !Instant.now().isBefore(order.claimDeadlineAt())) {
            throw notEligible();
        }
    }

    private static ApiException notEligible() {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "RETURN_NOT_ELIGIBLE",
                "Shop order is outside its return window");
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "RETURN_NOT_FOUND", "Return request not found");
    }

    private static ApiException badRequest(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    private static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}
