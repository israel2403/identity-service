package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.security.TokenIssuer.AccessToken;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserView;

record SessionTokens(UUID family, AccessToken access, RefreshToken refresh, Instant refreshExpires, UserView user) {
  Map<String, Object> document() {
    var attributes = Map.of(
        "accessToken", access.value(), "accessTokenExpiresAt", access.expiresAt().toString(),
        "refreshToken", refresh.value(), "refreshTokenExpiresAt", refreshExpires.toString());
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
