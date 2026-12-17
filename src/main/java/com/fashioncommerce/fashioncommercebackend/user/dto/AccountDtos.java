package com.fashioncommerce.fashioncommercebackend.user.dto;

import com.fashioncommerce.fashioncommercebackend.auth.dto.StrongPassword;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AccountDtos {
    private AccountDtos() { }

    public record AccountResponse(
            UUID id, String email, String phone, String displayName, String status,
            Instant emailVerifiedAt, Instant phoneVerifiedAt, Instant lastLoginAt,
            Instant createdAt, List<String> roles, String avatarKey, String avatarUrl) { }

    public record AvatarResponse(String avatarKey, String avatarUrl) { }

    public record UpdateAccountRequest(
            @Email @Size(max = 320) String email,
            @Size(max = 24) String phone,
            @Size(min = 1, max = 120) String displayName,
            @Size(max = 200) String currentPassword) { }

    public record ChangePasswordRequest(
            @Size(min = 1, max = 200) String currentPassword,
            @StrongPassword String newPassword) { }

    public record SessionResponse(
            UUID id, String deviceLabel, String userAgent, Instant createdAt,
            Instant lastUsedAt, Instant expiresAt, Instant revokedAt,
            String revokedReason, boolean active) { }
}
