package mx.edu.orizaba.nahuatlcorpus.identity_service.device;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * A phone as admins and the account's owner see it: never its key, id on the phone or release secret.
 * [signedIn]: it holds a live session. [releasedAt]/[releaseReason]: its latest release, if any.
 */
public record DeviceView(UUID id, UUID user, String name, Instant createdAt, Instant lastSeenAt, int pendingUploads,
    boolean signedIn, Instant releasedAt, String releaseReason, Instant uploadsUntil) {
  public static final String TYPE = "devices";

  /** ACTIVE holds the account; RELEASED was freed; INACTIVE stopped on its own (30 days without contact). */
  public String status() {
    if (releasedAt != null) {
      return "RELEASED";
    }
    return signedIn ? "ACTIVE" : "INACTIVE";
  }

  public Map<String, Object> resource() {
    var attributes = new LinkedHashMap<String, Object>();
    attributes.put("name", name);
    attributes.put("status", status());
    attributes.put("createdAt", createdAt.toString());
    attributes.put("lastSeenAt", lastSeenAt.toString());
    attributes.put("pendingUploads", pendingUploads);
    attributes.put("releasedAt", releasedAt == null ? null : releasedAt.toString());
    attributes.put("releaseReason", releaseReason);
    attributes.put("uploadsUntil", uploadsUntil == null ? null : uploadsUntil.toString());
    return Map.of("type", TYPE, "id", id.toString(), "attributes", attributes,
        "relationships", Map.of("user", Map.of("data", Map.of("type", "users", "id", user.toString()))));
  }
}
