package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.security.TokenIssuer.AccessToken;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserView;

/** [releaseSecret] is set only when a phone signs in: it lets the phone make release codes offline. */
record SessionTokens(UUID family, AccessToken access, RefreshToken refresh, Instant refreshExpires, UserView user,
    byte[] releaseSecret) {
  SessionTokens(UUID family, AccessToken access, RefreshToken refresh, Instant refreshExpires, UserView user) {
    this(family, access, refresh, refreshExpires, user, null);
  }

  Map<String, Object> document() {
    var attributes = new LinkedHashMap<String, Object>();
    attributes.put("accessToken", access.value());
    attributes.put("accessTokenExpiresAt", access.expiresAt().toString());
    attributes.put("refreshToken", refresh.value());
    attributes.put("refreshTokenExpiresAt", refreshExpires.toString());
    if (releaseSecret != null) {
      attributes.put("deviceReleaseSecret", Base64.getEncoder().encodeToString(releaseSecret));
    }
    var relationship = Map.of("data", Map.of("type", "users", "id", user.id().toString()));
    return Map.of(
        "data", Map.of("type", "sessions", "id", family.toString(), "attributes", attributes,
            "relationships", Map.of("user", relationship)),
        "included", List.of(user.resource()),
        "jsonapi", Map.of("version", "1.1"));
  }

  @Override
  public String toString() {
    return "SessionTokens[redacted]";
  }
}
