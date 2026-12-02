package com.fashioncommerce.fashioncommercebackend.auth.dto;

public record RegistrationVerificationResponse(String email, String registrationToken, long expiresIn) {
    @Override public String toString() { return "RegistrationVerificationResponse[REDACTED]"; }
}
