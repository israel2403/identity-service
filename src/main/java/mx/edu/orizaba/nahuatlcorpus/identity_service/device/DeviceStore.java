package mx.edu.orizaba.nahuatlcorpus.identity_service.device;

import java.security.SecureRandom;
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
  private static final SecureRandom RANDOM = new SecureRandom();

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
        SELECT d.id, d.device_uid, d.public_key, d.release_secret, d.name, d.last_seen_at,
               d.pending_uploads
        FROM identity_service.devices d
        WHERE d.user_id = ? AND d.device_uid <> ? AND d.released_at IS NULL
          AND EXISTS (SELECT 1 FROM identity_service.refresh_tokens t
                      WHERE t.device_id = d.id AND t.revoked_at IS NULL AND t.expires_at > ?)
        ORDER BY d.last_seen_at DESC LIMIT 1
        """, (row, index) -> new ActiveDevice(row.getObject("id", UUID.class),
            row.getObject("device_uid", UUID.class), row.getString("public_key"), row.getBytes("release_secret"),
            row.getString("name"),
            row.getObject("last_seen_at", OffsetDateTime.class).toInstant(), row.getInt("pending_uploads")),
        user, exceptUid, timestamp(now)).stream().findFirst();
  }

  /**
   * Creates the (phone, account) row, or reopens it after a release. Every sign-in replaces the
   * release secret, so release codes made before it stop working.
   */
  public Registration register(UUID deviceUid, UUID user, String publicKey, String name, Instant now) {
    byte[] secret = new byte[32];
    RANDOM.nextBytes(secret);
    var existing = find(deviceUid, user);
    if (existing.isPresent()) {
      jdbc.update("""
          UPDATE identity_service.devices
          SET name = ?, last_seen_at = ?, release_secret = ?, released_at = NULL,
              release_reason = NULL
          WHERE id = ?
          """, name, timestamp(now), secret, existing.get().id());
      return new Registration(existing.get().id(), secret);
    }
    UUID id = UUID.randomUUID();
    jdbc.update("""
        INSERT INTO identity_service.devices
          (id, device_uid, user_id, public_key, name, created_at, last_seen_at, release_secret)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """, id, deviceUid, user, publicKey, name, timestamp(now), timestamp(now), secret);
    return new Registration(id, secret);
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
        UPDATE identity_service.devices SET released_at = ?, release_reason = ?, release_secret = NULL
        WHERE id = ? AND released_at IS NULL
        """, timestamp(now), reason.name(), id);
  }

  /** The count a release code carried: what the freed phone still held when it made the code. */
  public void pending(UUID id, int pendingUploads) {
    jdbc.update("UPDATE identity_service.devices SET pending_uploads = ? WHERE id = ?", pendingUploads, id);
  }

  private static OffsetDateTime timestamp(Instant instant) {
    return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  public record StoredDevice(UUID id, String publicKey) {}

  public record ActiveDevice(UUID id, UUID deviceUid, String publicKey, byte[] releaseSecret, String name, Instant lastSeenAt, int pendingUploads) {
    @Override
    public String toString() {
      return "ActiveDevice[" + id + "]";
    }
  }

  /** [releaseSecret] goes to the phone once, in the sign-in response. */
  public record Registration(UUID id, byte[] releaseSecret) {
    @Override
    public String toString() {
      return "Registration[" + id + "]";
    }
  }

  public enum ReleaseReason { SIGNED_OUT, RELEASE_CODE, ADMIN }
}
