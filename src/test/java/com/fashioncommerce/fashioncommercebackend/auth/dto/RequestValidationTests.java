package com.fashioncommerce.fashioncommercebackend.auth.dto;

import jakarta.validation.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class RequestValidationTests {
    private static final String PROOF = "a".repeat(43);
    @Test void registrationRequiresProofAndValidProfileButNoEmailOrOtp() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            assertThat(validator.validate(new RegisterRequest(PROOF, "0901234567", "abcdefghijkl1", "A"))).isEmpty();
            assertThat(validator.validate(new RegisterRequest(null, "0901234567", "StrongPassword123", "Name"))).isNotEmpty();
            assertThat(validator.validate(new RegisterRequest("invalid", "0901234567", "StrongPassword123", "Name"))).isNotEmpty();
            assertThat(validator.validate(new RegisterRequest(PROOF, "+84901234567", "short1", "Name"))).isNotEmpty();
            assertThat(validator.validate(new RegisterRequest(PROOF, "84901234567", "longwithoutdigits", "Name"))).isNotEmpty();
            assertThat(validator.validate(new RegisterRequest(PROOF, "0901234567", "MậtKhẩu1".repeat(9), "Name"))).isNotEmpty();
            assertThat(validator.validate(new RegisterRequest(PROOF, "0123456789", "StrongPassword123", "Name"))).isNotEmpty();
            assertThat(validator.validate(new RegisterRequest(PROOF, "0901234567", "StrongPassword123", "N".repeat(121)))).isNotEmpty();
        }
    }
    @Test void verificationRequiresOnlyEmailAndOtpAndRedactsSecrets() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            var valid = new VerifyRegistrationEmailRequest("buyer@example.com", "123456");
            assertThat(validator.validate(valid)).isEmpty();
            assertThat(validator.validate(new VerifyRegistrationEmailRequest("invalid", "123"))).hasSize(2);
            assertThat(valid.toString()).doesNotContain("123456");
            assertThat(new RegistrationVerificationResponse("buyer@example.com", PROOF, 600).toString()).doesNotContain(PROOF);
            assertThat(new RegisterRequest(PROOF, "0901234567", "StrongPassword123", "Name").toString())
                    .doesNotContain(PROOF, "StrongPassword123");
        }
    }
}
