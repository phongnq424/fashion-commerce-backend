package com.fashioncommerce.fashioncommercebackend.auth.otp;

import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RegistrationTokenServiceTests {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final RegistrationTokenService service = new RegistrationTokenService(redis, Duration.ofMinutes(10));
    private static final String TOKEN = "a".repeat(43);
    private static final String EMAIL = "buyer@example.com";

    @AfterEach void clearTransaction() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) TransactionSynchronizationManager.clearSynchronization();
    }

    private void claimReturns(String result) {
        when(redis.execute(org.mockito.ArgumentMatchers.<RedisScript<String>>argThat(script -> script.getResultType() == String.class),
                anyList(), anyString(), anyString())).thenReturn(result);
    }

    private void verifyFinish(String operation) {
        verify(redis).execute(org.mockito.ArgumentMatchers.<RedisScript<Long>>argThat(script -> script.getResultType() == Long.class),
                anyList(), anyString(), eq(operation));
    }

    @Test void proofIsRandomHashedInRedisAndExpiresWithoutCreatingUserRecords() {
        @SuppressWarnings("unchecked") ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), eq(EMAIL), eq(Duration.ofMinutes(10)))).thenReturn(true);
        var first = service.issue(EMAIL);
        var second = service.issue(EMAIL);
        assertThat(first.registrationToken()).matches("[A-Za-z0-9_-]{43}").isNotEqualTo(second.registrationToken());
        assertThat(first.expiresIn()).isEqualTo(600);
        var keys = ArgumentCaptor.forClass(String.class);
        verify(values, times(2)).setIfAbsent(keys.capture(), eq(EMAIL), eq(Duration.ofMinutes(10)));
        assertThat(keys.getAllValues()).allSatisfy(key -> assertThat(key).doesNotContain(first.registrationToken(), second.registrationToken()));
        assertThat(first.toString()).doesNotContain(first.registrationToken());
    }

    @Test void expiredOrConsumedProofCannotRunRegistration() {
        claimReturns(null);
        var called = new AtomicBoolean();
        assertThatThrownBy(() -> service.withVerifiedEmail(TOKEN, email -> { called.set(true); return email; }))
                .isInstanceOf(ApiException.class).hasMessageContaining("expired");
        assertThat(called).isFalse();
    }

    @Test void simultaneousUseIsRejectedBeforeRegistrationRuns() {
        claimReturns("__BUSY__");
        var called = new AtomicBoolean();
        assertThatThrownBy(() -> service.withVerifiedEmail(TOKEN, email -> { called.set(true); return email; }))
                .isInstanceOf(ApiException.class).hasMessageContaining("already being processed");
        assertThat(called).isFalse();
    }

    @Test void invalidProofShapeDoesNotAccessRedis() {
        assertThatThrownBy(() -> service.withVerifiedEmail("invalid", email -> email)).isInstanceOf(ApiException.class);
        verifyNoInteractions(redis);
    }

    @Test void profileFailureReleasesProofForCorrectionInsteadOfConsumingIt() {
        claimReturns(EMAIL);
        assertThatThrownBy(() -> service.withVerifiedEmail(TOKEN, email -> { throw new IllegalArgumentException("Invalid phone"); }))
                .isInstanceOf(IllegalArgumentException.class);
        verifyFinish("release");
    }

    @Test void committedRegistrationConsumesProofOnlyAfterDatabaseCommit() {
        claimReturns(EMAIL);
        TransactionSynchronizationManager.initSynchronization();
        String verifiedEmail = service.withVerifiedEmail(TOKEN, email -> email);
        assertThat(verifiedEmail).isEqualTo(EMAIL);
        verify(redis, never()).execute(org.mockito.ArgumentMatchers.<RedisScript<Long>>argThat(script -> script.getResultType() == Long.class),
                anyList(), anyString(), anyString());
        TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));
        verifyFinish("consume");
    }

    @Test void databaseRollbackReleasesProofEvenWhenFailureHappensAfterServiceReturns() {
        claimReturns(EMAIL);
        TransactionSynchronizationManager.initSynchronization();
        service.withVerifiedEmail(TOKEN, email -> email);
        TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        verifyFinish("release");
    }
}
