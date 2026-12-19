package mx.edu.orizaba.nahuatlcorpus.identity_service.device;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** The caller holds the owner's user_accounts row lock in the current transaction. */
@Repository
@RequiredArgsConstructor
public class DeviceStore {
  private final JdbcTemplate jdbc;

  public Optional<StoredDevice> find(UUID deviceUid, UUID user) {
    return jdbc.query("""
        SELECT id, public_key FROM identity_service.devices WHERE device_uid = ? AND user_id = ?
        """, (row, index) -> new StoredDevice(row.getObject("id", UUID.class), row.getString("public_key")),
        deviceUid, user).stream().findFirst();
  }

  /** The account's device that still holds a live session, other than [exceptUid]. */
  public Optional<ActiveDevice> activeOther(UUID user, UUID exceptUid, Instant now) {
    return jdbc.query("""
        SELECT d.name, d.last_seen_at, d.pending_uploads FROM identity_service.devices d
        WHERE d.user_id = ? AND d.device_uid <> ? AND d.released_at IS NULL
          AND EXISTS (SELECT 1 FROM identity_service.refresh_tokens t
                      WHERE t.device_id = d.id AND t.revoked_at IS NULL AND t.expires_at > ?)
        ORDER BY d.last_seen_at DESC LIMIT 1
        """, (row, index) -> new ActiveDevice(row.getString("name"),
            row.getObject("last_seen_at", OffsetDateTime.class).toInstant(), row.getInt("pending_uploads")),
        user, exceptUid, timestamp(now)).stream().findFirst();
  }

  /** Creates the (phone, account) row, or reopens it after a release. Returns its id. */
  public UUID register(UUID deviceUid, UUID user, String publicKey, String name, Instant now) {
    var existing = find(deviceUid, user);
    if (existing.isPresent()) {
      jdbc.update("""
          UPDATE identity_service.devices
          SET name = ?, last_seen_at = ?, released_at = NULL, release_reason = NULL WHERE id = ?
          """, name, timestamp(now), existing.get().id());
      return existing.get().id();
    }
    UUID id = UUID.randomUUID();
    jdbc.update("""
        INSERT INTO identity_service.devices (id, device_uid, user_id, public_key, name, created_at, last_seen_at)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        """, id, deviceUid, user, publicKey, name, timestamp(now), timestamp(now));
    return id;
  }

  /** Records a contact from the phone; [pendingUploads] is null when the phone didn't report it. */
  public void seen(UUID id, Integer pendingUploads, Instant now) {
    jdbc.update("""
        UPDATE identity_service.devices
        SET last_seen_at = ?, pending_uploads = COALESCE(?, pending_uploads) WHERE id = ?
        """, timestamp(now), pendingUploads, id);
  }

  public void release(UUID id, ReleaseReason reason, Instant now) {
    jdbc.update("""
        UPDATE identity_service.devices SET released_at = ?, release_reason = ?
        WHERE id = ? AND released_at IS NULL
        """, timestamp(now), reason.name(), id);
  }

  private static OffsetDateTime timestamp(Instant instant) {
    return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  public record StoredDevice(UUID id, String publicKey) {}

  public record ActiveDevice(String name, Instant lastSeenAt, int pendingUploads) {}

  public enum ReleaseReason { SIGNED_OUT, RELEASE_CODE, ADMIN }
}
