package com.fashioncommerce.fashioncommercebackend.auth.otp;

import com.fashioncommerce.fashioncommercebackend.auth.email.RegistrationEmailSender;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RegistrationOtpServiceTests {
    final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    final RegistrationEmailSender mail = mock(RegistrationEmailSender.class);
    final RegistrationOtpService service = new RegistrationOtpService(redis, mail,
            new OtpProperties(Duration.ofMinutes(5), Duration.ofMinutes(1), 5, 10,
                    Base64.getEncoder().encodeToString(new byte[32])), Clock.systemUTC());

    void result(Long value) {
        when(redis.execute(org.mockito.ArgumentMatchers.<RedisScript<Long>>any(), anyList(), any(Object[].class)))
                .thenReturn(value);
    }

    @Test void oneAtomicRedisCallReservesLimitsAndChallengeBeforeEmail() {
        result(1L);
        assertThat(service.request("person@example.com", true).expiresIn()).isEqualTo(300);
        var order = inOrder(redis, mail);
        order.verify(redis).execute(org.mockito.ArgumentMatchers.<RedisScript<Long>>any(), anyList(), any(Object[].class));
        order.verify(mail).sendRegistrationOtp(eq("person@example.com"), matches("[0-9]{6}"), eq(Duration.ofMinutes(5)));
        verify(redis, never()).opsForValue();
    }

    @Test void cooldownAndDailyLimitsPreventDelivery() {
        result(-1L);
        assertThatThrownBy(() -> service.request("person@example.com", true)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getCode()).isEqualTo("AUTH_OTP_RESEND_TOO_SOON"));
        result(-2L);
        assertThatThrownBy(() -> service.request("person@example.com", true)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getCode()).isEqualTo("AUTH_OTP_DAILY_LIMIT"));
        verifyNoInteractions(mail);
    }

    @Test void mailFailureClearsChallengeAndCooldownAndRemainsAnError() {
        result(1L);
        doThrow(new IllegalStateException("mail unavailable")).when(mail).sendPasswordResetOtp(anyString(), anyString(), any());
        assertThatThrownBy(() -> service.requestPasswordReset("person@example.com", true)).isInstanceOf(IllegalStateException.class);
        verify(redis).delete(anyCollection());
    }

    @Test void unknownAccountDoesNotSendMail() {
        result(1L);
        service.requestPasswordReset("unknown@example.com", false);
        verifyNoInteractions(mail);
    }
}
