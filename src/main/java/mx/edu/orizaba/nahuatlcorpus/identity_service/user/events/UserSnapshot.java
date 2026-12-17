package mx.edu.orizaba.nahuatlcorpus.identity_service.user.events;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccount;

public record UserSnapshot(
    UUID userId,
    String fullName,
    List<String> roles,
    String status,
    String defaultVariant,
    int version,
    String createdAt,
    String updatedAt) {
  public UserSnapshot {
    roles = List.copyOf(roles);
  }

  public static UserSnapshot from(UserAccount account) {
    return new UserSnapshot(
        account.getId(),
        account.getFullname(),
        account.getRoles().stream().map(Enum::name).sorted().toList(),
        account.getStatus().name(),
        account.getDefaultVariant(),
        account.getVersion(),
        account.getCreatedAt().toString(),
        account.getUpdatedAt().toString());
  }

  Instant occurredAt(UserEventType type) {
    return Instant.parse(type == UserEventType.REGISTERED ? createdAt : updatedAt);
  }
}
