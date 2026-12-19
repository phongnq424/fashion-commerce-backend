package com.fashioncommerce.fashioncommercebackend.contracts;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.CRC32;
import static org.assertj.core.api.Assertions.assertThat;

/** Applied migrations are immutable; add a new version instead of editing these files. */
class AppliedMigrationChecksumTests {
    @Test void appliedV28RemainsUnchanged() throws Exception {
        assertChecksum("V28__marketplace_shipping_sandbox.sql", 1504635110);
    }

    @Test void reconciledV29RemainsUnchanged() throws Exception {
        assertChecksum("V29__delivery_cod_settlement_separation.sql", 671412448);
    }

    @Test void appliedAvatarV31RemainsUnchanged() throws Exception {
        assertChecksum("V31__user_cloudinary_avatar.sql", 484184282);
    }

    @Test void appliedVietQrV35RemainsUnchanged() throws Exception {
        assertChecksum("V35__vietqr_payment_lifecycle.sql", 209406889);
    }

    @Test void appliedCheckoutShippingV37RemainsUnchanged() throws Exception {
        assertChecksum("V37__checkout_shipping_plan.sql", 1395377300);
    }

    private static void assertChecksum(String file, int expected) throws Exception {
        CRC32 checksum = new CRC32();
        for (String line : Files.readAllLines(Path.of("src/main/resources/db/migration", file), StandardCharsets.UTF_8)) {
            checksum.update(line.replace("\uFEFF", "").getBytes(StandardCharsets.UTF_8));
        }
        assertThat((int) checksum.getValue())
                .as("Migration %s was already applied. Put changes in a NEW migration, never update this checksum assertion to hide an edit.", file)
                .isEqualTo(expected);
    }
}
