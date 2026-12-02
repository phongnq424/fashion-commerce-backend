package com.fashioncommerce.fashioncommercebackend.common.response;

import java.time.Instant;
import java.util.List;

public record ApiError(Instant timestamp, int status, String code, String message, String path,
                       List<FieldError> fieldErrors) {
    public ApiError {
        fieldErrors = fieldErrors == null ? List.of() : List.copyOf(fieldErrors);
    }

    public ApiError(Instant timestamp, int status, String code, String message, String path) {
        this(timestamp, status, code, message, path, List.of());
    }

    // Only the rule and field are exposed, never rejected input (passwords, OTPs, etc.).
    public record FieldError(String field, String code, String message) { }
}
