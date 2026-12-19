package com.fashioncommerce.fashioncommercebackend.commerce.service;

import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.ActiveReturnResponse;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.OrderRepository;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.ShopOrderRepository;
import com.fashioncommerce.fashioncommercebackend.common.asset.AssetUrlResolver;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderReceiptResponseTests {
    @Test
    void buyerResponseCarriesTheReceiptGuardAndActiveRequestForEachShop() throws Exception {
        UUID orderId = UUID.randomUUID(), shopOrderId = UUID.randomUUID(), returnId = UUID.randomUUID();
        ResultSet order = mock(ResultSet.class), shop = mock(ResultSet.class);
        when(order.getObject("id", UUID.class)).thenReturn(orderId);
        when(order.getString("recipient_snapshot")).thenReturn("{}");
        when(order.getString("payment_method")).thenReturn("COD");
        when(order.getString("status")).thenReturn("SHIPPED");
        when(order.getTimestamp("placed_at")).thenReturn(Timestamp.from(Instant.now()));
        when(shop.getObject("id", UUID.class)).thenReturn(shopOrderId);
        when(shop.getString("status")).thenReturn("DELIVERED");
        when(shop.getObject("active_return_id", UUID.class)).thenReturn(returnId);
        when(shop.getString("active_return_status")).thenReturn("REQUESTED");
        when(shop.getBoolean("receipt_confirmable")).thenReturn(false);

        JdbcTemplate jdbc = new JdbcTemplate() {
            @Override
            public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
                try {
                    if (sql.contains("from orders where id=?")) return List.of(mapper.mapRow(order, 0));
                    if (sql.contains("receipt_confirmable")) return List.of(mapper.mapRow(shop, 0));
                    return List.of();
                } catch (Exception error) { throw new AssertionError(error); }
            }
            @Override
            @SuppressWarnings("unchecked")
            public <T> T queryForObject(String sql, Class<T> type, Object... args) { return (T) Boolean.FALSE; }
        };
        ShopOrderRepository shipments = mock(ShopOrderRepository.class);
        var repository = new OrderRepository(jdbc, new ObjectMapper(), mock(AssetUrlResolver.class), shipments);
        var response = repository.order(UUID.randomUUID(), orderId).orElseThrow().shops().getFirst();
        assertThat(response.status()).isEqualTo("DELIVERED");
        assertThat(response.receiptConfirmable()).isFalse();
        assertThat(response.activeReturn()).isEqualTo(new ActiveReturnResponse(returnId, "REQUESTED"));

        // A rejected/cancelled claim no longer comes back as an active return in the read query.
        when(shop.getObject("active_return_id", UUID.class)).thenReturn(null);
        when(shop.getBoolean("receipt_confirmable")).thenReturn(true);
        response = repository.order(UUID.randomUUID(), orderId).orElseThrow().shops().getFirst();
        assertThat(response.receiptConfirmable()).isTrue();
        assertThat(response.activeReturn()).isNull();
    }
}
