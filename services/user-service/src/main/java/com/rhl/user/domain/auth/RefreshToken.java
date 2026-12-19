package com.rhl.user.domain.auth;

import com.rhl.common.id.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Opaque, single-use refresh token. Only its SHA-256 hash is stored. Each refresh rotates the
 * token inside the same family; presenting an already rotated token revokes the whole family
 * because it means the token was stolen (FR-IAM-007). The exception is a token rotated moments
 * ago: a page reloaded during a refresh never sees the answer and can only send the old one again.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "refresh_tokens")
public class RefreshToken {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    @Column(name = "token_hash", nullable = false)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    /** Last exchange for a new token; null when it was never used or was revoked without one. */
    @Column(name = "rotated_at")
    private Instant rotatedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public static RefreshToken issue(UUID userId, UUID familyId, String tokenHash, Instant expiresAt, Instant now) {
        RefreshToken token = new RefreshToken();
        token.id = UuidV7.random();
        token.userId = userId;
        token.familyId = familyId != null ? familyId : token.id;
        token.tokenHash = tokenHash;
        token.expiresAt = expiresAt;
        token.createdAt = now;
        return token;
    }

    public boolean isUsable(Instant now) {
        return revokedAt == null && expiresAt.isAfter(now);
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    /** Marks the token as exchanged. Repeating it within the leeway starts the leeway again. */
    public void rotate(Instant now) {
        if (revokedAt == null) {
            revokedAt = now;
        }
        rotatedAt = now;
    }

    /** Exchanged no longer than {@code leeway} ago and not expired. */
    public boolean isRotatedWithin(Duration leeway, Instant now) {
        return rotatedAt != null && !rotatedAt.plus(leeway).isBefore(now) && expiresAt.isAfter(now);
    }
}
