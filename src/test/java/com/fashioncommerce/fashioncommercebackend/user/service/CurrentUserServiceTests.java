package com.fashioncommerce.fashioncommercebackend.user.service;

import com.fashioncommerce.fashioncommercebackend.authorization.repository.AuthorizationRepository;
import com.fashioncommerce.fashioncommercebackend.common.audit.AuditLogRepository;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.security.jwt.RevokedAccessTokenRepository;
import com.fashioncommerce.fashioncommercebackend.user.dto.AccountDtos.*;
import com.fashioncommerce.fashioncommercebackend.user.entity.*;
import com.fashioncommerce.fashioncommercebackend.user.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CurrentUserServiceTests {
    @Test void currentProfileIncludesTheStoredCloudinaryAvatarOnEveryLoad() {
        User user = new User(userId, "person@example.com", null, "Person", now);
        user.changeAvatar("https://images.example/avatar.jpg", now);
        when(users.findById(userId)).thenReturn(Optional.of(user));
        assertThat(service.currentUser(userId).avatarUrl()).isEqualTo("https://images.example/avatar.jpg");
    }
    private final UserRepository users = mock(UserRepository.class);
    private final UserCredentialRepository credentials = mock(UserCredentialRepository.class);
    private final UserSessionRepository sessions = mock(UserSessionRepository.class);
    private final AuthorizationRepository authorization = mock(AuthorizationRepository.class);
    private final RevokedAccessTokenRepository revoked = mock(RevokedAccessTokenRepository.class);
    private final AuditLogRepository audit = mock(AuditLogRepository.class);
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder(4);
    private final Instant now = Instant.parse("2026-11-16T04:00:00Z");
    private final UUID userId = UUID.randomUUID();
    private final CurrentUserService service = new CurrentUserService(users, credentials, sessions,
            authorization, revoked, audit, passwords, Clock.fixed(now, ZoneOffset.UTC),
            new com.fashioncommerce.fashioncommercebackend.common.asset.AssetUrlResolver(""));

    @Test void sensitiveProfileChangeRequiresCurrentPassword() {
        User user = new User(userId, "old@example.com", "+84901234567", "Old", now, now);
        UserCredential credential = new UserCredential(userId, passwords.encode("CurrentPassword1"), now);
        when(users.lockById(userId)).thenReturn(Optional.of(user));
        when(credentials.findById(userId)).thenReturn(Optional.of(credential));

        assertThatThrownBy(() -> service.update(userId,
                new UpdateAccountRequest("new@example.com", null, null, "wrong")))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("ACCOUNT_CURRENT_PASSWORD_INVALID"));
        assertThat(user.getEmail()).isEqualTo("old@example.com");
        verify(users, never()).flush();
    }

    @Test void passwordChangeRevokesRefreshSessionsAndCurrentAccessToken() {
        User user = new User(userId, "user@example.com", "+84901234567", "User", now, now);
        UserCredential credential = new UserCredential(userId, passwords.encode("CurrentPassword1"), now);
        UUID tokenId = UUID.randomUUID();
        Instant expiresAt = now.plusSeconds(900);
        when(users.lockById(userId)).thenReturn(Optional.of(user));
        when(credentials.lockByUserId(userId)).thenReturn(Optional.of(credential));

        service.changePassword(userId, tokenId, expiresAt,
                new ChangePasswordRequest("CurrentPassword1", "DifferentPassword2"));

        assertThat(passwords.matches("DifferentPassword2", credential.getPasswordHash())).isTrue();
        verify(sessions).revokeAllByUserId(userId, now);
        verify(revoked).revoke(tokenId, userId, expiresAt, now);
        verify(audit).record(eq(userId), isNull(), eq("ACCOUNT_PASSWORD_CHANGED"), eq("USER"),
                eq(userId), anyMap());
    }

    @Test void sessionRevocationCannotAddressAnotherUsersSession() {
        when(users.findById(userId)).thenReturn(Optional.of(
                new User(userId, "user@example.com", "+84901234567", "User", now, now)));
        UUID sessionId = UUID.randomUUID();
        when(sessions.lockOwned(userId, sessionId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.revokeSession(userId, sessionId))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("ACCOUNT_SESSION_NOT_FOUND"));
    }
}
