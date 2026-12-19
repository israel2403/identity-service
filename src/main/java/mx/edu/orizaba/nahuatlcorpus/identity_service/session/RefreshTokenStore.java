package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class RefreshTokenStore {
  private final JdbcTemplate jdbc;

  Optional<UUID> owner(byte[] hash) {
    return jdbc.query("""
        SELECT user_id FROM identity_service.refresh_tokens WHERE token_hash = ?
        """, (row, index) -> row.getObject("user_id", UUID.class), hash).stream().findFirst();
  }

  Optional<StoredToken> find(byte[] hash) {
    return jdbc.query("""
        SELECT id, family_id, roles_version, expires_at, revoked_at, device_id
        FROM identity_service.refresh_tokens WHERE token_hash = ?
        """, (row, index) -> {
          var revoked = row.getObject("revoked_at", OffsetDateTime.class);
          return new StoredToken(
              row.getObject("id", UUID.class), row.getObject("family_id", UUID.class),
              row.getInt("roles_version"), row.getObject("expires_at", OffsetDateTime.class).toInstant(),
              revoked != null, row.getObject("device_id", UUID.class));
        }, hash).stream().findFirst();
  }

  void insert(UUID id, UUID family, UUID user, int rolesVersion, byte[] hash, Instant issued, Instant expires,
      UUID device) {
    jdbc.update("""
        INSERT INTO identity_service.refresh_tokens
          (id, family_id, user_id, roles_version, token_hash, issued_at, expires_at, device_id)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """, id, family, user, rolesVersion, hash, timestamp(issued), timestamp(expires), device);
  }

  void replace(UUID id, UUID successor, Instant now) {
    jdbc.update("""
        UPDATE identity_service.refresh_tokens
        SET revoked_at = ?, rotated_at = ?, replaced_by = ? WHERE id = ?
        """, timestamp(now), timestamp(now), successor, id);
  }

  void revokeFamily(UUID family, Instant now) {
    jdbc.update("""
        UPDATE identity_service.refresh_tokens SET revoked_at = ?
        WHERE family_id = ? AND revoked_at IS NULL
        """, timestamp(now), family);
  }

  // The caller holds the owner's user_accounts row lock in the current transaction.
  public void revokeDevice(UUID device, Instant now) {
    jdbc.update("""
        UPDATE identity_service.refresh_tokens SET revoked_at = ?
        WHERE device_id = ? AND revoked_at IS NULL
        """, timestamp(now), device);
  }

  // The caller holds the user_accounts row lock in the current transaction.
  public void revokeUser(UUID user, Instant now) {
    jdbc.update("""
        UPDATE identity_service.refresh_tokens SET revoked_at = ?
        WHERE user_id = ? AND revoked_at IS NULL
        """, timestamp(now), user);
  }

  private static OffsetDateTime timestamp(Instant instant) {
    return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  /** [device] is null for sessions started before phones were registered. */
  record StoredToken(UUID id, UUID family, int rolesVersion, Instant expiresAt, boolean revoked, UUID device) {}
}
