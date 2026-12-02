package com.fashioncommerce.fashioncommercebackend.auth.otp;

import com.fashioncommerce.fashioncommercebackend.auth.dto.RegistrationVerificationResponse;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/** Short-lived email proof, not a login token. No user, password or profile is stored here. */
@Service
public class RegistrationTokenService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(RegistrationTokenService.class);
    private static final DefaultRedisScript<String> CLAIM = new DefaultRedisScript<>("""
            local email = redis.call('GET', KEYS[1])
            if not email then return nil end
            if not redis.call('SET', KEYS[2], ARGV[1], 'NX', 'PX', ARGV[2]) then return '__BUSY__' end
            return email
            """, String.class);
    private static final DefaultRedisScript<Long> FINISH = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[2]) ~= ARGV[1] then return 0 end
            if ARGV[2] == 'consume' then redis.call('DEL', KEYS[1]) end
            redis.call('DEL', KEYS[2])
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;
    private final Duration ttl;

    public RegistrationTokenService(StringRedisTemplate redis,
                                    @Value("${auth.registration-token-ttl:10m}") Duration ttl) {
        if (ttl.isNegative() || ttl.isZero()) throw new IllegalArgumentException("Registration token TTL must be positive");
        this.redis = redis;
        this.ttl = ttl;
    }

    public RegistrationVerificationResponse issue(String email) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        try {
            if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key(token), email, ttl))) throw unavailable();
            return new RegistrationVerificationResponse(email, token, ttl.toSeconds());
        } catch (DataAccessException ex) {
            throw unavailable();
        }
    }

    public <T> T withVerifiedEmail(String token, Function<String, T> registration) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) throw expired();
        String proofKey = key(token);
        List<String> keys = List.of(proofKey, proofKey + ":lock");
        String owner = UUID.randomUUID().toString();
        String email;
        try {
            email = redis.execute(CLAIM, keys, owner, Long.toString(Duration.ofMinutes(5).toMillis()));
        } catch (DataAccessException ex) {
            throw unavailable();
        }
        if (email == null) throw expired();
        if (email.equals("__BUSY__")) throw new ApiException(HttpStatus.CONFLICT,
                "AUTH_REGISTRATION_IN_PROGRESS", "Registration is already being processed; please wait");

        boolean transactional = TransactionSynchronizationManager.isSynchronizationActive();
        if (transactional) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    finish(keys, owner, status == STATUS_COMMITTED);
                }
            });
        }
        try {
            T result = registration.apply(email);
            if (!transactional) finish(keys, owner, true);
            return result;
        } catch (RuntimeException | Error ex) {
            if (!transactional) finish(keys, owner, false);
            throw ex;
        }
    }

    private void finish(List<String> keys, String owner, boolean consume) {
        try {
            redis.execute(FINISH, keys, owner, consume ? "consume" : "release");
        } catch (DataAccessException ex) {
            // DB uniqueness still prevents a second account; leftover proofs/locks expire on their own.
            LOG.warn("Registration proof cleanup temporarily unavailable");
        }
    }

    private String key(String token) {
        try {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
            return "auth:registration:{" + hash + "}";
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    private ApiException expired() {
        return new ApiException(HttpStatus.BAD_REQUEST, "AUTH_REGISTRATION_TOKEN_INVALID_OR_EXPIRED",
                "Email verification has expired or was already used; verify your email again");
    }

    private ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AUTH_OTP_TEMPORARILY_UNAVAILABLE",
                "Email verification service is temporarily unavailable");
    }
}
