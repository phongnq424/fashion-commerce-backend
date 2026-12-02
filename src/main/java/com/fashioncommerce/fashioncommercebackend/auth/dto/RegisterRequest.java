package com.fashioncommerce.fashioncommercebackend.auth.dto;

import jakarta.validation.constraints.*;

public record RegisterRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}",
                                      message = "A valid email verification token is required") String registrationToken,
                              @NotBlank @Pattern(regexp = "^(?:\\+84|84|0)[35789][0-9]{8}$",
                                      message = "Enter a Vietnamese mobile number starting with 03, 05, 07, 08 or 09 (or +84/84)") String phone,
                              @StrongPassword String password,
                              @NotBlank @Size(max = 120) String displayName) {
    @Override public String toString() { return "RegisterRequest[REDACTED]"; }
}
