import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.zip.CRC32;

/** One-time, narrowly scoped recovery for the V29 mismatch observed on 2026-12-17. */
public class RecoverV29Checksum {
    static final int OLD = -2131544012, CURRENT = 671412448;
    static final String FILE = "V29__delivery_cod_settlement_separation.sql";

    public static void main(String[] args) throws Exception {
        boolean apply = Arrays.asList(args).contains("--apply");
        var crc = new CRC32();
        for (String line : Files.readAllLines(Path.of("src/main/resources/db/migration/" + FILE), StandardCharsets.UTF_8)) {
            crc.update(line.replace("\uFEFF", "").getBytes(StandardCharsets.UTF_8));
        }
        require((int) crc.getValue() == CURRENT, "Local V29 changed again; stop and inspect the migration");
        Properties env = new Properties();
        try (var reader = Files.newBufferedReader(Path.of(".env"))) { env.load(reader); }
        String url = "jdbc:postgresql://" + env.getProperty("DB_HOST") + "/" + env.getProperty("DB_NAME") + "?sslmode=require";
        try (var connection = DriverManager.getConnection(url, env.getProperty("DB_USERNAME"), env.getProperty("DB_PASSWORD"))) {
            connection.setReadOnly(!apply);
            connection.setAutoCommit(false);
            try {
                try (var statement = connection.createStatement()) {
                    statement.execute("set local lock_timeout='5s'");
                    statement.execute("set local statement_timeout='15s'");
                }
                String history = "select installed_rank,version,description,type,script,checksum,installed_on,success from flyway_schema_history where version='29'";
                String backup;
                try (var statement = connection.createStatement(); var rows = statement.executeQuery(history + (apply ? " for update" : ""))) {
                    require(rows.next(), "V29 history missing");
                    require(FILE.equals(rows.getString("script")) && rows.getBoolean("success"), "V29 is not the expected successful migration");
                    int checksum = rows.getInt("checksum");
                    require(checksum == OLD || checksum == CURRENT, "Unknown V29 checksum; stop");
                    backup = "version=29\nscript=" + FILE + "\nchecksum=" + checksum + "\ninstalled_rank="
                            + rows.getInt("installed_rank") + "\ninstalled_on=" + rows.getString("installed_on") + "\nsuccess=true\n";
                    require(!rows.next(), "More than one V29 history row");
                    if (checksum == CURRENT) { System.out.println("V29 checksum already matches; no write performed."); connection.rollback(); return; }
                }
                // Verify every added column and the new table before touching metadata.
                for (String column : List.of("shipments.booking_attempt", "shipments.last_provider_error",
                        "shipping_event_inbox.occurred_at", "shipping_disputes.resolved_by", "shipping_disputes.resolution_note",
                        "shop_orders.buyer_received_confirmed_at", "seller_settlement_releases.id", "seller_settlement_releases.shop_id",
                        "seller_settlement_releases.shop_order_id", "seller_settlement_releases.cod_collection_id",
                        "seller_settlement_releases.provider_mode", "seller_settlement_releases.ledger_mode",
                        "seller_settlement_releases.collected_minor", "seller_settlement_releases.refunded_minor",
                        "seller_settlement_releases.release_reason", "seller_settlement_releases.released_at")) {
                    String[] parts = column.split("\\.");
                    require(exists(connection, "select exists(select 1 from information_schema.columns where table_schema=current_schema() and table_name=? and column_name=?)", parts[0], parts[1]), "Missing column " + column);
                }
                for (String constraint : List.of("ck_shipments_status_allowed", "ck_shipments_booking_attempt",
                        "ck_shipping_disputes_resolution", "uq_seller_settlement_releases_order", "uq_seller_settlement_releases_cod",
                        "ck_seller_settlement_releases_amounts", "ck_seller_settlement_releases_mode", "ck_seller_settlement_releases_reason")) {
                    require(exists(connection, "select exists(select 1 from pg_constraint where connamespace=current_schema()::regnamespace and conname=?)", constraint), "Missing constraint " + constraint);
                }
                for (String index : List.of("ix_shipping_event_inbox_shipment", "ix_shipping_disputes_shop", "ix_seller_settlement_releases_shop")) {
                    require(exists(connection, "select exists(select 1 from pg_indexes where schemaname=current_schema() and indexname=?)", index), "Missing index " + index);
                }
                require(exists(connection, "select to_regclass('seller_settlement_simulations') is null"), "Obsolete simulation table still exists");
                for (String pair : List.of("CUSTOMER:order.confirm_received_own", "PLATFORM_FINANCE_OPERATOR:platform.settlement.read",
                        "PLATFORM_FINANCE_OPERATOR:platform.cod.reconcile", "PLATFORM_OPERATIONS:platform.shipping.operate",
                        "PLATFORM_OPERATIONS:platform.cod.collect", "SHOP_OWNER:shop.shipping.request", "SHOP_OWNER:shop.shipping.dispute",
                        "SHOP_OWNER:shop.cod.read", "SHOP_STAFF:shop.shipping.request", "SHOP_STAFF:shop.shipping.dispute", "SHOP_STAFF:shop.cod.read")) {
                    String[] parts = pair.split(":");
                    require(exists(connection, "select exists(select 1 from role_permissions rp join roles r on r.id=rp.role_id join permissions p on p.id=rp.permission_id where r.code=? and p.code=?)", parts[0], parts[1]), "Missing role grant " + pair);
                }
                require(!exists(connection, "select exists(select 1 from role_permissions rp join roles r on r.id=rp.role_id join permissions p on p.id=rp.permission_id where r.scope='SHOP' and p.code in ('shop.shipping.update','shop.cod.manage'))"), "Old shop write permissions still granted");
                System.out.println("V29 schema objects and role grants verified. Expected old checksum: " + OLD);
                if (!apply) { connection.rollback(); System.out.println("Read-only check complete. No database change."); return; }
                Path output = Path.of("target/migration-recovery"); Files.createDirectories(output);
                Path snapshot = output.resolve("v29-history-before-" + System.currentTimeMillis() + ".properties");
                Files.writeString(snapshot, backup, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
                try (var statement = connection.prepareStatement("update flyway_schema_history set checksum=? where version='29' and script=? and checksum=? and success=true")) {
                    statement.setInt(1, CURRENT); statement.setString(2, FILE); statement.setInt(3, OLD);
                    require(statement.executeUpdate() == 1, "History changed concurrently; transaction rolled back");
                }
                connection.commit();
                System.out.println("Updated only V29 checksum " + OLD + " -> " + CURRENT + ". Backup: " + snapshot);
            } catch (Exception ex) { connection.rollback(); throw ex; }
        } catch (SQLException ex) {
            System.err.println("Database recovery stopped; SQLState=" + ex.getSQLState()); System.exit(1);
        }
    }
    static boolean exists(Connection c, String sql, String... args) throws SQLException {
        try (var s = c.prepareStatement(sql)) { for (int i=0; i<args.length; i++) s.setString(i+1, args[i]);
            try (var r=s.executeQuery()) { return r.next() && r.getBoolean(1); } }
    }
    static void require(boolean test, String message) { if (!test) throw new IllegalStateException(message); }
}
