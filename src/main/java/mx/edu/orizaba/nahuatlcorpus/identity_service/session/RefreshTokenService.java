package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.security.TokenIssuer;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccount;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountRepository;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserStatus;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserView;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RefreshTokenService {
  private static final Duration REFRESH_TTL = Duration.ofDays(30);

  private final RefreshTokenStore store;
  private final UserAccountRepository accounts;
  private final TokenIssuer issuer;
  private final Clock clock;

  @Transactional
  public SessionTokens start(UUID userId) {
    var user = accounts.lockById(userId)
        .orElseThrow(() -> new JsonApiFailure(ErrorCode.INVALID_CREDENTIALS));
    if (user.getStatus() != UserStatus.ACTIVE) {
      throw new JsonApiFailure(ErrorCode.ACCOUNT_DISABLED);
    }
    return issue(user, UUID.randomUUID(), UUID.randomUUID(), now());
  }

  @Transactional
  public Optional<SessionTokens> rotate(String value) {
    var token = RefreshToken.parse(value);
    if (token.isEmpty()) {
      return Optional.empty();
    }
    byte[] hash = token.get().hash();
    // Lock the owner before looking at token state. All mutations for this owner serialize,
    // including rotations, replay, and role/status changes.
    var user = store.owner(hash).flatMap(accounts::lockById);
    if (user.isEmpty()) {
      return Optional.empty();
    }
    var current = store.find(hash);
    if (current.isEmpty()) {
      return Optional.empty();
    }

    var row = current.get();
    var account = user.get();
    Instant now = now();
    if (row.revoked()) {
      store.revokeFamily(row.family(), now);
      // A normal return commits revocation before the controller responds with 401.
      return Optional.empty();
    }
    if (!row.expiresAt().isAfter(now) || row.rolesVersion() != account.getRolesVersion()
        || account.getStatus() != UserStatus.ACTIVE) {
      return Optional.empty();
    }
    UUID successor = UUID.randomUUID();
    var session = issue(account, row.family(), successor, now);
    store.replace(row.id(), successor, now);
    return Optional.of(session);
  }

  @Transactional
  public void logout(UUID userId, String value) {
    var token = RefreshToken.parse(value);
    if (token.isEmpty()) {
      return;
    }
    byte[] hash = token.get().hash();
    if (store.owner(hash).filter(userId::equals).flatMap(accounts::lockById).isEmpty()) {
      return;
    }
    store.find(hash).ifPresent(row -> store.revokeFamily(row.family(), now()));
  }

  private SessionTokens issue(UserAccount account, UUID family, UUID id, Instant now) {
    var user = UserView.from(account);
    var access = issuer.issue(user, account.getRolesVersion());
    var refresh = RefreshToken.generate();
    Instant expires = now.plus(REFRESH_TTL);
    store.insert(id, family, user.id(), account.getRolesVersion(), refresh.hash(), now, expires);
    return new SessionTokens(family, access, refresh, expires, user);
  }

  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS);
  }
}
