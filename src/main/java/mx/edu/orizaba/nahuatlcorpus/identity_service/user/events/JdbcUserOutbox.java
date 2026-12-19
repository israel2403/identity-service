package mx.edu.orizaba.nahuatlcorpus.identity_service.user.events;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Repository
@RequiredArgsConstructor
public class JdbcUserOutbox implements UserEvents {
  private final JdbcTemplate jdbc;
  private final ObjectMapper json;

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void append(UserEventType type, UserSnapshot snapshot) {
    // Sequence allocation follows transaction commit order, even across service replicas.
    jdbc.execute("LOCK TABLE identity_service.outbox IN SHARE ROW EXCLUSIVE MODE");
    jdbc.update("""
        INSERT INTO identity_service.outbox (event_id, type, aggregate_id, payload, created_at)
        VALUES (?, ?, ?, CAST(? AS jsonb), ?)
        """, UUID.randomUUID(), type.wireName(), snapshot.userId(), json.writeValueAsString(snapshot),
        OffsetDateTime.ofInstant(snapshot.occurredAt(type), ZoneOffset.UTC));
  }

  /**
   * A NotificationRequested for notification-service, keyed by [user]. Kept in the same outbox, and
   * so in the same transaction as the change it reports.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void appendNotification(UUID user, JsonNode request, Instant occurredAt) {
    jdbc.execute("LOCK TABLE identity_service.outbox IN SHARE ROW EXCLUSIVE MODE");
    jdbc.update("""
        INSERT INTO identity_service.outbox (event_id, type, aggregate_id, payload, created_at, stream)
        VALUES (?, 'NotificationRequested', ?, CAST(? AS jsonb), ?, 'notifications')
        """, UUID.randomUUID(), user, json.writeValueAsString(request),
        OffsetDateTime.ofInstant(occurredAt, ZoneOffset.UTC));
  }

  public boolean tryAcquireRelay() {
    return Boolean.TRUE.equals(jdbc.queryForObject(
        "SELECT pg_try_advisory_xact_lock(hashtext('identity_service.outbox.relay')::bigint)",
        Boolean.class));
  }

  /** Account events only. */
  public List<PendingEvent> unpublished(int limit) {
    return unpublished(limit, Set.of(USERS));
  }

  public List<PendingEvent> unpublished(int limit, Set<String> streams) {
    return jdbc.query("""
        SELECT seq, event_id, type, aggregate_id, payload, created_at, stream
        FROM identity_service.outbox WHERE published_at IS NULL AND stream = ANY (?) ORDER BY seq LIMIT ?
        """, (row, index) -> new PendingEvent(
        row.getLong("seq"), row.getObject("event_id", UUID.class), row.getString("type"),
        row.getObject("aggregate_id", UUID.class), json.readTree(row.getString("payload")),
        row.getObject("created_at", OffsetDateTime.class).toInstant(), row.getString("stream")),
        streams.toArray(String[]::new), limit);
  }

  public void markPublished(List<Long> sequences) {
    String placeholders = String.join(", ", Collections.nCopies(sequences.size(), "?"));
    int updated = jdbc.update("""
        UPDATE identity_service.outbox SET published_at = clock_timestamp()
        WHERE published_at IS NULL AND seq IN (%s)
        """.formatted(placeholders), sequences.toArray());
    if (updated != sequences.size()) {
      throw new IllegalStateException("Outbox batch changed before marking");
    }
  }

  public static final String USERS = "users";
  public static final String NOTIFICATIONS = "notifications";

  public record PendingEvent(
      long seq, UUID eventId, String type, UUID userId, JsonNode data, Instant occurredAt, String stream) {}
}
