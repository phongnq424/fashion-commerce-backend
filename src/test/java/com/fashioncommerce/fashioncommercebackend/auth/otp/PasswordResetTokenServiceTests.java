package com.fashioncommerce.fashioncommercebackend.auth.otp;

import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PasswordResetTokenServiceTests {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final PasswordResetTokenService service = new PasswordResetTokenService(redis, Duration.ofMinutes(10));

    @Test void verifiedUserGetsShortLivedOpaqueProofStoredByHash() {
        @SuppressWarnings("unchecked") ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), anyString(), eq(Duration.ofMinutes(10)))).thenReturn(true);
        UUID userId = UUID.randomUUID();

        var proof = service.issue(userId);

        assertThat(proof.resetToken()).matches("[A-Za-z0-9_-]{43}");
        assertThat(proof.expiresIn()).isEqualTo(600);
        assertThat(proof.toString()).doesNotContain(proof.resetToken());
        var key = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(values).setIfAbsent(key.capture(), eq(userId.toString()), eq(Duration.ofMinutes(10)));
        assertThat(key.getValue()).startsWith("auth:password-reset:").doesNotContain(proof.resetToken());
    }

    @Test void proofCanBeConsumedOnlyOnce() {
        String token = "a".repeat(43);
        UUID userId = UUID.randomUUID();
        when(redis.execute(org.mockito.ArgumentMatchers.<RedisScript<String>>any(), anyList()))
                .thenReturn(userId.toString(), null);

        assertThat(service.consume(token)).isEqualTo(userId);
        assertThatThrownBy(() -> service.consume(token)).isInstanceOf(ApiException.class)
                .hasMessageContaining("already used");
    }

    @Test void malformedProofNeverAccessesRedis() {
        assertThatThrownBy(() -> service.consume("invalid")).isInstanceOf(ApiException.class);
        verifyNoInteractions(redis);
    }
}
