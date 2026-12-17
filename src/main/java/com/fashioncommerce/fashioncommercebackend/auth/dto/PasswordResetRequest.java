package com.fashioncommerce.fashioncommercebackend.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record PasswordResetRequest(
        @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String resetToken,
        @StrongPassword String newPassword) {
    @Override public String toString() { return "PasswordResetRequest[REDACTED]"; }
}
