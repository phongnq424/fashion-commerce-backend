package com.fashioncommerce.fashioncommercebackend.admin;

import jakarta.validation.constraints.*;
import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.OrderResponse;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class AdminDtos {
    private AdminDtos() { }

    public record UserSummary(UUID id, String email, String phone, String displayName, String status,
                              long version, List<String> roles, Instant lastLoginAt, Instant createdAt) { }
    public record UserDetail(UUID id, String email, String phone, String displayName, String status,
                             String statusReason, UUID statusChangedBy, Instant statusChangedAt,
                             long version, List<String> roles, Instant emailVerifiedAt,
                             Instant phoneVerifiedAt, Instant lastLoginAt, Instant createdAt) { }
    public record UserStatusRequest(@NotBlank @Size(max = 500) String reason, @Min(0) long expectedVersion) { }

    public record PermissionResponse(UUID id, String featureCode, String code, String description) { }
    public record RoleResponse(UUID id, String code, String name, String description, boolean system,
                               boolean active, long version, List<String> permissions) { }
    public record CreateRoleRequest(
            @NotBlank @Pattern(regexp = "[A-Z][A-Z0-9_]{2,79}") String code,
            @NotBlank @Size(max = 120) String name,
            @Size(max = 1000) String description,
            Set<UUID> permissionIds) { }
    public record UpdateRoleRequest(@NotBlank @Size(max = 120) String name,
                                    @Size(max = 1000) String description,
                                    @Min(0) long expectedVersion) { }
    public record ReplaceRolePermissionsRequest(@NotNull Set<UUID> permissionIds,
                                                @Min(0) long expectedVersion) { }
    public record RoleStatusRequest(@NotBlank @Size(max = 500) String reason,
                                    @Min(0) long expectedVersion) { }

    public record OrderSummary(UUID id, String orderNumber, UUID buyerId, String buyerEmail,
                               String status, String paymentMethod, long grandTotalMinor, String currency,
                               int shopCount, int itemCount, String paymentStatus, Instant placedAt) { }
    public record OrderDetail(UUID buyerId, String buyerEmail, OrderResponse order) { }

    public record ReviewSummary(UUID id, UUID buyerId, String buyerDisplayName, UUID productId,
                                String productName, UUID shopId, String shopName, int rating,
                                String title, String body, List<String> mediaKeys, String sellerReply,
                                String status, String moderationReason,
                                Instant createdAt, Instant updatedAt) { }
    public record ReviewDecisionRequest(@NotBlank @Size(max = 2000) String reason) { }
}
