package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import org.springframework.security.crypto.password.PasswordEncoder;

@Entity
@Table(name = "user_accounts", schema = "identity_service")
@Getter
public class UserAccount {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  @Column(nullable = false, updatable = false)
  private UUID id;

  @Column(nullable = false, length = 100)
  private String fullname;

  @Column(nullable = false, length = 254, updatable = false)
  private String email;

  @Getter(AccessLevel.NONE)
  @Column(name = "password_hash", nullable = false, columnDefinition = "text")
  private String passwordHash;

  @Getter(AccessLevel.NONE)
  @ElementCollection
  @CollectionTable(
      schema = "identity_service",
      name = "user_roles",
      joinColumns = @JoinColumn(name = "user_id"))
  @Column(name = "role", nullable = false, length = 16)
  @Enumerated(EnumType.STRING)
  private Set<Role> roles = new HashSet<>();

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 16)
  private UserStatus status;

  @Column(name = "roles_version", nullable = false)
  private int rolesVersion;

  @Version
  @Column(nullable = false)
  private int version;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "default_variant", length = 64)
  private String defaultVariant;

  protected UserAccount() {}

  public UserAccount(String fullName, String email, String encodedPassword) {
    this(fullName, email, encodedPassword, Set.of(Role.CONTRIBUTOR), UserStatus.ACTIVE);
  }

  UserAccount(String fullName, String email, String encodedPassword, Set<Role> roles, UserStatus status) {
    this.fullname = fullName;
    this.email = email;
    this.passwordHash = encodedPassword;
    this.roles.addAll(roles);
    this.status = status;
    this.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    this.updatedAt = createdAt;
  }

  public boolean matchesPassword(String raw, PasswordEncoder encoder) {
    return encoder.matches(raw, passwordHash);
  }

  public Set<Role> getRoles() {
    return Set.copyOf(roles);
  }

  void update(String fullname, String defaultVariant, Set<Role> nextRoles, UserStatus nextStatus) {
    if (!roles.equals(nextRoles) || status != nextStatus) {
      rolesVersion++;
      roles.clear();
      roles.addAll(nextRoles);
      status = nextStatus;
    }
    if (!this.fullname.equals(fullname)
        || !Objects.equals(this.defaultVariant, defaultVariant)) {
      this.fullname = fullname;
      this.defaultVariant = defaultVariant;
    }
    this.updatedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
  }
}
