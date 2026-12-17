package com.fashioncommerce.fashioncommercebackend.auth.dto;

public record PasswordResetVerificationResponse(String resetToken, long expiresIn) {
    @Override public String toString() { return "PasswordResetVerificationResponse[REDACTED]"; }
}
