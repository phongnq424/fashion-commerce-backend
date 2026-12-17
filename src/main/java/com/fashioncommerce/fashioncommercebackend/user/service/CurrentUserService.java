package com.fashioncommerce.fashioncommercebackend.user.service;

import com.fashioncommerce.fashioncommercebackend.auth.service.AuthenticationService;
import com.fashioncommerce.fashioncommercebackend.auth.service.PhoneNumberNormalizer;
import com.fashioncommerce.fashioncommercebackend.authorization.repository.AuthorizationRepository;
import com.fashioncommerce.fashioncommercebackend.common.audit.AuditLogRepository;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import com.fashioncommerce.fashioncommercebackend.security.jwt.RevokedAccessTokenRepository;
import com.fashioncommerce.fashioncommercebackend.user.dto.AccountDtos.*;
import com.fashioncommerce.fashioncommercebackend.user.entity.*;
import com.fashioncommerce.fashioncommercebackend.user.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

@Service
public class CurrentUserService {
    private final UserRepository users;
    private final UserCredentialRepository credentials;
    private final UserSessionRepository sessions;
    private final AuthorizationRepository authorization;
    private final RevokedAccessTokenRepository revokedAccessTokens;
    private final AuditLogRepository audit;
    private final PasswordEncoder passwords;
    private final Clock clock;
    private final com.fashioncommerce.fashioncommercebackend.common.asset.AssetUrlResolver assetUrls;

    public CurrentUserService(UserRepository users, UserCredentialRepository credentials,
                              UserSessionRepository sessions, AuthorizationRepository authorization,
                              RevokedAccessTokenRepository revokedAccessTokens, AuditLogRepository audit,
                              PasswordEncoder passwords, Clock clock,
                              com.fashioncommerce.fashioncommercebackend.common.asset.AssetUrlResolver assetUrls) {
        this.users = users; this.credentials = credentials; this.sessions = sessions;
        this.authorization = authorization; this.revokedAccessTokens = revokedAccessTokens;
        this.audit = audit; this.passwords = passwords; this.clock = clock;
        this.assetUrls = assetUrls;
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'account.read_own', #userId)")
    public AccountResponse currentUser(UUID userId) { return response(activeUser(userId)); }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'account.update_own', #userId)")
    public AccountResponse update(UUID userId, UpdateAccountRequest request) {
        User user = users.lockById(userId).filter(User::isActive).orElseThrow(CurrentUserService::unauthorized);
        String email = request.email() == null ? user.getEmail() : AuthenticationService.normalizeEmail(request.email());
        String phone = request.phone() == null ? user.getPhone() : PhoneNumberNormalizer.normalizeVietnameseMobile(request.phone());
        String displayName = request.displayName() == null ? user.getDisplayName() : request.displayName().strip();
        if (displayName.isEmpty()) throw bad("ACCOUNT_DISPLAY_NAME_INVALID", "Display name is required");

        boolean emailChanged = !email.equals(user.getEmail());
        boolean phoneChanged = !Objects.equals(phone, user.getPhone());
        boolean nameChanged = !displayName.equals(user.getDisplayName());
        if (!emailChanged && !phoneChanged && !nameChanged) return response(user);
        if ((emailChanged || phoneChanged) && !validCurrentPassword(userId, request.currentPassword())) {
            throw bad("ACCOUNT_CURRENT_PASSWORD_INVALID", "Current password is invalid");
        }

        List<String> fields = new ArrayList<>();
        if (emailChanged) fields.add("email");
        if (phoneChanged) fields.add("phone");
        if (nameChanged) fields.add("displayName");
        user.updateProfile(email, phone, displayName, clock.instant());
        users.flush();
        audit.record(userId, null, "ACCOUNT_PROFILE_UPDATED", "USER", userId, Map.of("fields", fields));
        return response(user);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'account.password.change_own', #userId)")
    public void changePassword(UUID userId, UUID tokenId, Instant tokenExpiresAt, ChangePasswordRequest request) {
        users.lockById(userId).filter(User::isActive).orElseThrow(CurrentUserService::unauthorized);
        UserCredential credential = credentials.lockByUserId(userId).orElseThrow(CurrentUserService::unauthorized);
        if (!passwordMatches(request.currentPassword(), credential.getPasswordHash())) {
            throw bad("ACCOUNT_CURRENT_PASSWORD_INVALID", "Current password is invalid");
        }
        if (passwords.matches(request.newPassword(), credential.getPasswordHash())) {
            throw bad("ACCOUNT_PASSWORD_UNCHANGED", "New password must be different from the current password");
        }
        Instant now = clock.instant();
        credential.changePassword(passwords.encode(request.newPassword()), now);
        sessions.revokeAllByUserId(userId, now);
        revokedAccessTokens.revoke(tokenId, userId, tokenExpiresAt, now);
        audit.record(userId, null, "ACCOUNT_PASSWORD_CHANGED", "USER", userId, Map.of("sessionsRevoked", true));
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'account.sessions.manage_own', #userId)")
    public SliceResponse<SessionResponse> sessions(UUID userId, int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) {
            throw bad("PAGINATION_INVALID", "Limit must be 1-100 and offset must be non-negative");
        }
        activeUser(userId);
        Instant now = clock.instant();
        List<UserSession> rows = sessions.findOwned(userId, limit + 1, offset);
        boolean more = rows.size() > limit;
        List<SessionResponse> items = (more ? rows.subList(0, limit) : rows).stream()
                .map(session -> response(session, now)).toList();
        return new SliceResponse<>(items, limit, offset, more);
    }

    @Transactional
    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'account.sessions.manage_own', #userId)")
    public void revokeSession(UUID userId, UUID sessionId) {
        activeUser(userId);
        UserSession session = sessions.lockOwned(userId, sessionId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "ACCOUNT_SESSION_NOT_FOUND", "Login session not found"));
        if (session.getRevokedAt() == null) {
            session.revoke(userId, "Revoked by account owner", clock.instant());
            audit.record(userId, null, "ACCOUNT_SESSION_REVOKED", "USER_SESSION", sessionId, Map.of());
        }
    }

    private User activeUser(UUID userId) {
        return users.findById(userId).filter(User::isActive).orElseThrow(CurrentUserService::unauthorized);
    }
    private boolean validCurrentPassword(UUID userId, String value) {
        return credentials.findById(userId).map(c -> passwordMatches(value, c.getPasswordHash())).orElse(false);
    }
    private boolean passwordMatches(String value, String hash) {
        return value != null && value.getBytes(StandardCharsets.UTF_8).length <= 72 && passwords.matches(value, hash);
    }
    private AccountResponse response(User user) {
        return new AccountResponse(user.getId(), user.getEmail(), user.getPhone(), user.getDisplayName(),
                user.getStatus(), user.getEmailVerifiedAt(), user.getPhoneVerifiedAt(), user.getLastLoginAt(),
                user.getCreatedAt(), authorization.platformRoles(user.getId()), user.getAvatarKey(),
                assetUrls.publicUrl(user.getAvatarKey()));
    }
    private static SessionResponse response(UserSession session, Instant now) {
        return new SessionResponse(session.getId(), session.getDeviceLabel(), session.getUserAgent(),
                session.getCreatedAt(), session.getLastUsedAt(), session.getExpiresAt(), session.getRevokedAt(),
                session.getRevokedReason(), session.isValid(now));
    }
    private static ApiException bad(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }
    private static ApiException unauthorized() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_UNAUTHORIZED", "Authentication required");
    }
}
