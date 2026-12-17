package com.fashioncommerce.fashioncommercebackend.user.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "user_sessions")
public class UserSession implements org.springframework.data.domain.Persistable<UUID> {
    // Assigned UUIDs otherwise cause save() to SELECT then merge even for a brand-new login.
    @Transient private boolean newSession = true;
    @Id private UUID id;
    @Column(name = "user_id", nullable = false) private UUID userId;
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "refresh_token_hash", nullable = false, length = 64, columnDefinition = "char(64)") private String refreshTokenHash;
    @Column(name = "device_label", length = 120) private String deviceLabel;
    @Column(name = "user_agent", columnDefinition = "text") private String userAgent;
    @Column(name = "expires_at", nullable = false) private Instant expiresAt;
    @Column(name = "revoked_at") private Instant revokedAt;
    @Column(name = "last_used_at") private Instant lastUsedAt;
    @Column(name = "revoked_by") private UUID revokedBy;
    @Column(name = "revoked_reason", length = 255) private String revokedReason;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;

    protected UserSession() { }
    public UserSession(UUID id, UUID userId, String hash, Instant now, Instant expiresAt) {
        this(id, userId, hash, now, expiresAt, null, null);
    }
    public UserSession(UUID id, UUID userId, String hash, Instant now, Instant expiresAt,
                       String deviceLabel, String userAgent) {
        this.id = id; this.userId = userId; refreshTokenHash = hash; createdAt = now; this.expiresAt = expiresAt;
        this.deviceLabel = deviceLabel; this.userAgent = userAgent;
    }
    public UUID getId() { return id; }
    @Override @Transient public boolean isNew() { return newSession; }
    @PostLoad @PostPersist void markStored() { newSession = false; }
    public UUID getUserId() { return userId; }
    public String getRefreshTokenHash() { return refreshTokenHash; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public String getDeviceLabel() { return deviceLabel; }
    public String getUserAgent() { return userAgent; }
    public Instant getLastUsedAt() { return lastUsedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public String getRevokedReason() { return revokedReason; }
    public boolean isValid(Instant now) { return revokedAt == null && expiresAt.isAfter(now); }
    public void rotate(String hash, Instant now) { refreshTokenHash = hash; lastUsedAt = now; }
    public void revoke(Instant now) { revokedAt = now; }
    public void revoke(UUID actorId, String reason, Instant now) {
        if (revokedAt != null) return;
        revokedAt = now; revokedBy = actorId; revokedReason = reason;
    }
}
