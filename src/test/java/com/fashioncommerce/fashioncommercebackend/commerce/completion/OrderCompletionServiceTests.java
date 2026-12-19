package com.fashioncommerce.fashioncommercebackend.commerce.completion;

import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository.ShopOrderStateRow;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.PlatformTransactionManager;

import java.sql.ResultSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrderCompletionServiceTests {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final ShopOrderRepository orders = mock(ShopOrderRepository.class);
    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private final UUID buyerId = UUID.randomUUID(), orderId = UUID.randomUUID();
    private final UUID shopId = UUID.randomUUID(), shopOrderId = UUID.randomUUID();
    private final ResultSet target = mock(ResultSet.class);
    private OrderCompletionService service;

    @BeforeEach
    @SuppressWarnings({"unchecked", "rawtypes"})
    void setUp() throws Exception {
        service = new OrderCompletionService(jdbc, orders, notifications, mock(PlatformTransactionManager.class));
        when(target.getObject("shop_id", UUID.class)).thenReturn(shopId);
        when(target.getString("status")).thenReturn("DELIVERED");
        when(jdbc.query(anyString(), any(RowMapper.class), eq(shopOrderId), eq(orderId), eq(buyerId)))
                .thenAnswer(call -> List.of(((RowMapper) call.getArgument(1)).mapRow(target, 0)));
        when(orders.forUpdate(shopId, shopOrderId)).thenReturn(Optional.of(state("DELIVERED")));
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq(shopOrderId))).thenReturn(false);
    }

    @Test
    void returnOpenedAfterTheInitialReadStillBlocksReceiptUnderTheOrderLock() {
        // The first snapshot has no return. The locked recheck sees the newly submitted REQUESTED claim.
        when(jdbc.queryForObject(anyString(), eq(Boolean.class), eq(shopOrderId))).thenReturn(true);

        assertThatThrownBy(() -> service.confirmReceived(buyerId, orderId, shopOrderId))
                .isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.getCode()).isEqualTo("RETURN_IN_PROGRESS");
                    assertThat(error.getStatus().value()).isEqualTo(409);
                });
        var sequence = inOrder(orders, jdbc);
        sequence.verify(orders).forUpdate(shopId, shopOrderId);
        sequence.verify(jdbc).queryForObject(anyString(), eq(Boolean.class), eq(shopOrderId));
        verify(jdbc, never()).update(contains("buyer_received_confirmed_at"), eq(shopOrderId));
        verify(orders, never()).transition(any(), anyString(), any(), anyString());
        verifyNoInteractions(notifications);
    }

    @Test
    void deliveredOrderCanCompleteOnceTheClaimIsClosed() {
        service.confirmReceived(buyerId, orderId, shopOrderId);
        verify(jdbc).update(contains("buyer_received_confirmed_at"), eq(shopOrderId));
        verify(orders).transition(eq(state("DELIVERED")), eq("COMPLETED"), eq(buyerId), anyString());
        verify(orders).synchronizeOrder(eq(orderId), eq(buyerId), anyString());
    }

    @Test
    void repeatedConfirmationOfAnAlreadyConfirmedOrderDoesNotCompleteItAgain() throws Exception {
        when(target.getBoolean("confirmed")).thenReturn(true);
        when(orders.forUpdate(shopId, shopOrderId)).thenReturn(Optional.of(state("COMPLETED")));
        service.confirmReceived(buyerId, orderId, shopOrderId);
        verify(jdbc, never()).update(contains("buyer_received_confirmed_at"), eq(shopOrderId));
        verify(orders, never()).transition(any(), anyString(), any(), anyString());
    }

    @Test
    void shippedButNotDeliveredOrderCannotBeConfirmed() {
        when(orders.forUpdate(shopId, shopOrderId)).thenReturn(Optional.of(state("SHIPPED")));
        assertThatThrownBy(() -> service.confirmReceived(buyerId, orderId, shopOrderId))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.getCode()).isEqualTo("SHOP_ORDER_NOT_DELIVERED"));
        verify(jdbc, never()).update(contains("buyer_received_confirmed_at"), eq(shopOrderId));
    }

    private ShopOrderStateRow state(String status) {
        return new ShopOrderStateRow(shopOrderId, orderId, shopId, status, 30_000, buyerId, "SHIPPED");
    }
}
