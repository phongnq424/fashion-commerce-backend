package com.fashioncommerce.fashioncommercebackend.finance;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShippingSettlementTests {
    @Test
    void sellerPaysCarrierDifferenceAndRetryCannotChargeItTwice() {
        LedgerJdbc jdbc = new LedgerJdbc(25_000);
        ShopFinanceRepository repository = new ShopFinanceRepository(jdbc);
        repository.settleCod(jdbc.shop, jdbc.order, null, null, Instant.now());
        // Buyer agreed to 159,000 + 19,000 shipping; carrier ultimately charges 25,000.
        assertThat(jdbc.amounts).containsExactly(178_000L, -7_950L, -25_000L);
        assertThat(jdbc.balance).isEqualTo(159_000 - 7_950 - 6_000);
        repository.settleCod(jdbc.shop, jdbc.order, null, null, Instant.now());
        assertThat(jdbc.amounts).hasSize(3);
        assertThat(jdbc.balance).isEqualTo(145_050);
    }

    @Test
    void carrierCostEqualToCheckoutLeavesOnlyMerchandiseLessPlatformFee() {
        LedgerJdbc jdbc = new LedgerJdbc(19_000);
        new ShopFinanceRepository(jdbc).settleCod(jdbc.shop, jdbc.order, null, null, Instant.now());
        assertThat(jdbc.balance).isEqualTo(159_000 - 7_950);
    }

    /** Exercise real row mapping and ledger posting with an in-memory transport, without a live database. */
    private static class LedgerJdbc extends JdbcTemplate {
        final UUID shop = UUID.randomUUID(), order = UUID.randomUUID(), settlement = UUID.randomUUID();
        final long carrier;
        final List<Long> amounts = new ArrayList<>();
        final Set<String> types = new HashSet<>();
        long balance, version;
        boolean settled;
        LedgerJdbc(long carrier) { this.carrier = carrier; }

        @Override
        public int update(String sql, Object... args) {
            if (sql.contains("update shop_finance_accounts set available_balance_minor")) {
                assertThat(((Number) args[4]).longValue()).isEqualTo(version);
                balance = ((Number) args[0]).longValue();
                version++;
            } else if (sql.contains("insert into shop_finance_entries")) {
                types.add((String) args[1]);
                amounts.add(((Number) args[2]).longValue());
            } else if (sql.contains("update shop_finance_settlements set cod_collection_id=?")) settled = true;
            return 1;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T queryForObject(String sql, Class<T> type, Object... args) {
            return (T) Boolean.valueOf(types.contains(args[0]));
        }

        @Override
        public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
            try {
                ResultSet rs = mock(ResultSet.class);
                when(rs.getObject("id", UUID.class)).thenReturn(settlement);
                when(rs.getObject("shop_id", UUID.class)).thenReturn(shop);
                when(rs.getObject("shop_order_id", UUID.class)).thenReturn(order);
                when(rs.getLong("gross_sales_minor")).thenReturn(178_000L);
                when(rs.getLong("fee_base_minor")).thenReturn(159_000L);
                when(rs.getInt("platform_fee_rate_bp")).thenReturn(500);
                when(rs.getLong("platform_fee_minor")).thenReturn(7_950L);
                when(rs.getLong("carrier_fee_minor")).thenReturn(carrier);
                when(rs.getString("status")).thenReturn(settled ? "SETTLED" : "PENDING_RECONCILIATION");
                when(rs.getLong("available_balance_minor")).thenReturn(balance);
                when(rs.getLong("version")).thenReturn(version);
                return List.of(mapper.mapRow(rs, 0));
            } catch (SQLException ex) { throw new AssertionError(ex); }
        }
    }
}
