package com.fashioncommerce.fashioncommercebackend.auth.dto;

import jakarta.validation.constraints.*;

public record VerifyRegistrationEmailRequest(
        @NotBlank @Email @Size(max = 320) String email,
        @NotBlank @Pattern(regexp = "[0-9]{6}", message = "Enter the 6-digit verification code") String otp) {
    @Override public String toString() { return "VerifyRegistrationEmailRequest[REDACTED]"; }
}
