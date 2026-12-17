package com.fashioncommerce.fashioncommercebackend.user.entity;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Persistable;
import java.time.Instant;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

class UserSessionPersistenceTests {
    @Test void assignedUuidSessionInsertsDirectlyAndLoadedSessionStaysAnUpdateDuringRotation() {
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        UserSession session = new UserSession(id, UUID.randomUUID(), "hash", now, now.plusSeconds(3600));
        assertThat(session).isInstanceOf(Persistable.class);
        assertThat(session.isNew()).isTrue();
        session.markStored(); // JPA invokes this callback both after persist and after load.
        session.rotate("rotated", now.plusSeconds(1));
        assertThat(session.isNew()).isFalse();
        assertThat(session.getId()).isEqualTo(id);
        assertThat(session.getRefreshTokenHash()).isEqualTo("rotated");
    }
}
