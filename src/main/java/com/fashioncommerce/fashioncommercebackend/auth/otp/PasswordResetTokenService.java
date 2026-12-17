package com.fashioncommerce.fashioncommercebackend.auth.otp;

import com.fashioncommerce.fashioncommercebackend.auth.dto.PasswordResetVerificationResponse;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/** One-use password reset proof bound to a user id, not a login session. */
@Service
public class PasswordResetTokenService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final DefaultRedisScript<String> CONSUME = new DefaultRedisScript<>("""
            local userId = redis.call('GET', KEYS[1])
            if userId then redis.call('DEL', KEYS[1]) end
            return userId
            """, String.class);

    private final StringRedisTemplate redis;
    private final Duration ttl;

    public PasswordResetTokenService(StringRedisTemplate redis,
                                     @Value("${auth.password-reset-token-ttl:10m}") Duration ttl) {
        if (ttl.isNegative() || ttl.isZero()) throw new IllegalArgumentException("Password reset token TTL must be positive");
        this.redis = redis;
        this.ttl = ttl;
    }

    public PasswordResetVerificationResponse issue(UUID userId) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        try {
            if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key(token), userId.toString(), ttl))) throw unavailable();
        } catch (DataAccessException ex) {
            throw unavailable();
        }
        return new PasswordResetVerificationResponse(token, ttl.toSeconds());
    }

    public UUID consume(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) throw expired();
        try {
            String userId = redis.execute(CONSUME, List.of(key(token)));
            if (userId == null) throw expired();
            return UUID.fromString(userId);
        } catch (DataAccessException ex) {
            throw unavailable();
        }
    }

    private String key(String token) {
        try {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
            return "auth:password-reset:{" + hash + "}";
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    private static ApiException expired() {
        return new ApiException(HttpStatus.BAD_REQUEST, "AUTH_PASSWORD_RESET_TOKEN_INVALID_OR_EXPIRED",
                "Password reset verification has expired or was already used; request a new code");
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AUTH_OTP_TEMPORARILY_UNAVAILABLE",
                "Password reset verification service is temporarily unavailable");
    }
}
