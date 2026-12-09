package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public record UserView(
    UUID id,
    String fullname,
    String email,
    Set<Role> roles,
    UserStatus status,
    String defaultVariant,
    Instant createdAt,
    int version) {

  public UserView {
    roles = Set.copyOf(roles);
  }

  public static UserView from(UserAccount user) {
    return new UserView(
        user.getId(), user.getFullname(), user.getEmail(), user.getRoles(), user.getStatus(),
        user.getDefaultVariant(), user.getCreatedAt(), user.getVersion());
  }

  public String selfLink() {
    return "/api/v1/users/" + id;
  }

  public Map<String, Object> resource() {
    var attributes = new LinkedHashMap<String, Object>();
    attributes.put("fullname", fullname);
    attributes.put("email", email);
    attributes.put("roles", roles.stream().sorted().toList());
    attributes.put("status", status);
    attributes.put("defaultVariant", defaultVariant);
    attributes.put("createdAt", createdAt.toString());
    return Map.of(
        "type", "users",
        "id", id.toString(),
        "attributes", attributes,
        "meta", Map.of("version", version),
        "links", Map.of("self", selfLink()));
  }
}
