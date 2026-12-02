package com.fashioncommerce.fashioncommercebackend.common.exception;

import com.fashioncommerce.fashioncommercebackend.common.response.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(ApiExceptionHandler.class);
    @ExceptionHandler(ApiException.class)
    ResponseEntity<ApiError> handleApi(ApiException ex, HttpServletRequest request) {
        return error(ex.getStatus(), ex.getCode(), ex.getMessage(), request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> invalidBody(MethodArgumentNotValidException ex, HttpServletRequest request) {
        var fields = ex.getBindingResult().getFieldErrors().stream()
                .map(field -> new ApiError.FieldError(field.getField(), field.getCode(), field.getDefaultMessage()))
                .distinct()
                .sorted(Comparator.comparing(ApiError.FieldError::field).thenComparing(ApiError.FieldError::code))
                .toList();
        return validationError(fields, request);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<ApiError> invalidConstraints(ConstraintViolationException ex, HttpServletRequest request) {
        var fields = ex.getConstraintViolations().stream()
                .map(violation -> new ApiError.FieldError(violation.getPropertyPath().toString(),
                        violation.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName(),
                        violation.getMessage()))
                .sorted(Comparator.comparing(ApiError.FieldError::field).thenComparing(ApiError.FieldError::code))
                .toList();
        return validationError(fields, request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> unreadableBody(HttpMessageNotReadableException ex, HttpServletRequest request) {
        // Parser exception messages can contain submitted secrets; use a safe explanation instead.
        return error(HttpStatus.BAD_REQUEST, "REQUEST_INVALID",
                "Request body is missing, malformed, or contains unsupported fields", request);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ApiError> invalidType(MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
        return validationError(List.of(new ApiError.FieldError(ex.getName(), "TypeMismatch",
                "Value has an invalid type")), request);
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    ResponseEntity<ApiError> missingHeader(MissingRequestHeaderException ex, HttpServletRequest request) {
        return validationError(List.of(new ApiError.FieldError(ex.getHeaderName(), "NotBlank",
                "Required request header is missing")), request);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    ResponseEntity<ApiError> missingParameter(MissingServletRequestParameterException ex, HttpServletRequest request) {
        return validationError(List.of(new ApiError.FieldError(ex.getParameterName(), "NotBlank",
                "Required request parameter is missing")), request);
    }

    private ResponseEntity<ApiError> validationError(List<ApiError.FieldError> fields, HttpServletRequest request) {
        String names = fields.stream().map(ApiError.FieldError::field).distinct().collect(Collectors.joining(", "));
        String message = names.isEmpty() ? "Request validation failed" : "Validation failed for: " + names;
        return ResponseEntity.badRequest().body(new ApiError(Instant.now(), 400, "REQUEST_INVALID",
                message, request.getRequestURI(), fields));
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ApiError> denied(AccessDeniedException ex, HttpServletRequest request) {
        return error(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "Access denied", request);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ApiError> missing(NoResourceFoundException ex, HttpServletRequest request) {
        return error(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Resource not found", request);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiError> method(HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {
        return error(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "Method not allowed", request);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ApiError> mediaType(HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
        return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "MEDIA_TYPE_UNSUPPORTED", "Use application/json", request);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ApiError> conflict(DataIntegrityViolationException ex, HttpServletRequest request) {
        // Constraint names are matched internally; SQL detail is never included in the response.
        String constraint = constraintName(ex);
        if ("ix_users_3".equals(constraint))
            return error(HttpStatus.CONFLICT, "AUTH_EMAIL_EXISTS", "Email already registered", request);
        if ("ix_users_4".equals(constraint))
            return error(HttpStatus.CONFLICT, "AUTH_PHONE_EXISTS", "Phone already registered", request);
        if ("ix_seller_applications_3".equals(constraint))
            return error(HttpStatus.CONFLICT, "SELLER_APPLICATION_ACTIVE_EXISTS", "An active seller application already exists", request);
        if ("ix_seller_applications_4".equals(constraint))
            return error(HttpStatus.CONFLICT, "SELLER_ALREADY_APPROVED", "The user is already an approved seller", request);
        if ("uq_shops_owner_user_id".equals(constraint))
            return error(HttpStatus.CONFLICT, "SHOP_OWNER_LIMIT_REACHED", "A seller can own only one shop", request);
        if ("uq_shops_application_id".equals(constraint))
            return error(HttpStatus.CONFLICT, "SHOP_APPLICATION_ALREADY_USED", "The seller application already has a shop", request);
        if ("uq_shops_slug".equals(constraint))
            return error(HttpStatus.CONFLICT, "SHOP_SLUG_EXISTS", "Shop slug already exists", request);
        if ("uq_shop_members_shop_id_user_id".equals(constraint))
            return error(HttpStatus.CONFLICT, "SHOP_MEMBER_EXISTS", "The user is already associated with this shop", request);
        if ("ix_shop_ownership_transfers_pending_shop".equals(constraint))
            return error(HttpStatus.CONFLICT, "SHOP_TRANSFER_PENDING_EXISTS", "The shop already has a pending ownership transfer", request);
        if ("ix_seller_onboardings_active_user".equals(constraint))
            return error(HttpStatus.CONFLICT, "SELLER_ONBOARDING_ACTIVE_EXISTS", "An active seller onboarding already exists", request);
        if ("uq_product_variants_shop_id_seller_sku".equals(constraint))
            return error(HttpStatus.CONFLICT, "PRODUCT_SKU_EXISTS", "SKU already exists in this shop", request);
        if ("uq_product_variants_product_id_option_signature".equals(constraint))
            return error(HttpStatus.CONFLICT, "PRODUCT_VARIANT_COMBINATION_EXISTS", "Variant option combination already exists", request);
        if ("uq_products_shop_id_slug".equals(constraint))
            return error(HttpStatus.CONFLICT, "PRODUCT_SLUG_EXISTS", "Product slug already exists in this shop", request);
        if ("ix_products_5".equals(constraint))
            return error(HttpStatus.CONFLICT, "PRODUCT_CODE_EXISTS", "Product code already exists in this shop", request);
        if ("ix_product_moderation_cases_open_reporter".equals(constraint))
            return error(HttpStatus.CONFLICT, "PRODUCT_REPORT_ACTIVE_EXISTS", "You already have an active report for this product", request);
        if ("ix_user_addresses_2".equals(constraint))
            return error(HttpStatus.CONFLICT, "ADDRESS_DEFAULT_CONFLICT", "Default address changed; reload and retry", request);
        if ("ix_checkout_snapshots_ready_buyer".equals(constraint))
            return error(HttpStatus.CONFLICT, "CHECKOUT_SNAPSHOT_CONFLICT", "Checkout changed; retry preview", request);
        if ("uq_return_shipments_tracking".equals(constraint))
            return error(HttpStatus.CONFLICT, "RETURN_TRACKING_EXISTS", "Return tracking number already exists", request);
        if ("uq_refunds_return_request".equals(constraint))
            return error(HttpStatus.CONFLICT, "RETURN_ALREADY_REFUNDED", "Return request already has a refund", request);
        if ("ix_refunds_3".equals(constraint))
            return error(HttpStatus.CONFLICT, "REFUND_REFERENCE_EXISTS", "Refund reference already exists", request);
        if ("uq_vouchers_code".equals(constraint))
            return error(HttpStatus.CONFLICT, "VOUCHER_CODE_EXISTS", "Voucher code already exists", request);
        if ("ix_voucher_redemptions_4".equals(constraint))
            return error(HttpStatus.CONFLICT, "VOUCHER_SHOP_ALREADY_APPLIED", "Shop order already has a voucher", request);
        if ("uq_roles_code".equals(constraint))
            return error(HttpStatus.CONFLICT, "ROLE_CODE_EXISTS", "Role code already exists", request);
        if ("uq_shop_payout_requests_idempotency".equals(constraint))
            return error(HttpStatus.CONFLICT, "PAYOUT_IDEMPOTENCY_CONFLICT", "Idempotency key is already in use", request);
        if ("uq_shop_payout_requests_reference".equals(constraint))
            return error(HttpStatus.CONFLICT, "PAYOUT_REFERENCE_EXISTS", "Payment reference already exists", request);
        return internal(ex, request);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> internal(Exception ex, HttpServletRequest request) {
        // Do not serialize exception messages, request bodies, SQL parameters or credentials.
        LOG.error("Unhandled API failure type={} path={}", ex.getClass().getSimpleName(), request.getRequestURI());
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "An internal error occurred", request);
    }

    private ResponseEntity<ApiError> error(HttpStatus status, String code, String message, HttpServletRequest request) {
        return ResponseEntity.status(status).body(new ApiError(Instant.now(), status.value(), code, message, request.getRequestURI()));
    }

    private String constraintName(DataIntegrityViolationException ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof org.hibernate.exception.ConstraintViolationException violation
                    && violation.getConstraintName() != null) return violation.getConstraintName();
            String message = cause.getMessage();
            if (message == null) continue;
            for (String known : new String[]{"ix_users_3", "ix_users_4", "ix_seller_applications_3",
                    "ix_seller_applications_4", "uq_shops_owner_user_id", "uq_shops_application_id",
                    "uq_shops_slug", "uq_shop_members_shop_id_user_id", "ix_shop_ownership_transfers_pending_shop",
                    "ix_seller_onboardings_active_user", "uq_product_variants_shop_id_seller_sku",
                    "uq_product_variants_product_id_option_signature", "uq_products_shop_id_slug", "ix_products_5",
                    "ix_product_moderation_cases_open_reporter", "ix_user_addresses_2",
                    "ix_checkout_snapshots_ready_buyer", "uq_return_shipments_tracking",
                    "uq_refunds_return_request", "ix_refunds_3", "uq_vouchers_code",
                    "ix_voucher_redemptions_4", "uq_roles_code", "uq_shop_payout_requests_idempotency",
                    "uq_shop_payout_requests_reference"}) {
                if (message.contains(known)) return known;
            }
        }
        return null;
    }
}
