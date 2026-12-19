package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import mx.edu.orizaba.nahuatlcorpus.identity_service.device.DeviceKeys;
import mx.edu.orizaba.nahuatlcorpus.identity_service.device.DeviceLogin;
import mx.edu.orizaba.nahuatlcorpus.identity_service.device.DevicePolicy;
import mx.edu.orizaba.nahuatlcorpus.identity_service.device.DeviceStore;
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
  private final DeviceStore devices;
  private final DevicePolicy policy;

  @Transactional
  public SessionTokens start(UUID userId) {
    return start(userId, null, null);
  }

  /**
   * Starts a session. With a [device], the phone must prove it holds its key, and the account must not
   * be signed in on another phone: then 409 DEVICE_IN_USE names that phone. Called only after the
   * password was checked, so the answer never reveals whether an account exists.
   */
  @Transactional
  public SessionTokens start(UUID userId, DeviceLogin device, String email) {
    var user = accounts.lockById(userId)
        .orElseThrow(() -> new JsonApiFailure(ErrorCode.INVALID_CREDENTIALS));
    if (user.getStatus() != UserStatus.ACTIVE) {
      throw new JsonApiFailure(ErrorCode.ACCOUNT_DISABLED);
    }
    Instant now = now();
    UUID deviceId = device == null ? null : bindDevice(userId, device, email, now);
    return issue(user, UUID.randomUUID(), UUID.randomUUID(), now, deviceId);
  }

  private UUID bindDevice(UUID userId, DeviceLogin device, String email, Instant now) {
    var known = devices.find(device.deviceUid(), userId);
    if (known.isPresent() && !known.get().publicKey().equals(device.publicKey())) {
      throw JsonApiFailure.pointer(ErrorCode.INVALID_VALUE, "/data/attributes/devicePublicKey");
    }
    var key = DeviceKeys.parse(device.publicKey())
        .orElseThrow(() -> JsonApiFailure.pointer(ErrorCode.INVALID_VALUE, "/data/attributes/devicePublicKey"));
    if (!DeviceKeys.verify(key, device.message(email), device.proof())) {
      throw JsonApiFailure.pointer(ErrorCode.INVALID_VALUE, "/data/attributes/deviceProof");
    }
    if (Duration.between(device.signedAtInstant(), now).abs().compareTo(DevicePolicy.CLOCK_TOLERANCE) > 0) {
      throw JsonApiFailure.pointer(ErrorCode.INVALID_VALUE, "/data/attributes/deviceSignedAt");
    }
    devices.activeOther(userId, device.deviceUid(), now).ifPresent(other -> {
      throw JsonApiFailure.withMeta(ErrorCode.DEVICE_IN_USE, Map.of(
          "deviceName", other.name(),
          "lastSeenAt", other.lastSeenAt().toString(),
          "pendingUploads", other.pendingUploads()));
    });
    return devices.register(device.deviceUid(), userId, device.publicKey(), device.name(), now);
  }

  @Transactional
  public Optional<SessionTokens> rotate(String value) {
    return rotate(value, null);
  }

  /** [pendingUploads]: how many recordings the phone still holds, as it reports; null if not sent. */
  @Transactional
  public Optional<SessionTokens> rotate(String value, Integer pendingUploads) {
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
    if (row.device() == null && policy.required()) {
      // Started before phones were registered: the phone must sign in again and name itself.
      return Optional.empty();
    }
    UUID successor = UUID.randomUUID();
    var session = issue(account, row.family(), successor, now, row.device());
    store.replace(row.id(), successor, now);
    if (row.device() != null) {
      devices.seen(row.device(), pendingUploads, now);
    }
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
    Instant now = now();
    store.find(hash).ifPresent(row -> {
      store.revokeFamily(row.family(), now);
      if (row.device() != null) {
        // Signing out frees the phone: every session it still holds ends with it.
        store.revokeDevice(row.device(), now);
        devices.release(row.device(), DeviceStore.ReleaseReason.SIGNED_OUT, now);
      }
    });
  }

  private SessionTokens issue(UserAccount account, UUID family, UUID id, Instant now, UUID device) {
    var user = UserView.from(account);
    var access = issuer.issue(user, account.getRolesVersion());
    var refresh = RefreshToken.generate();
    Instant expires = now.plus(REFRESH_TTL);
    store.insert(id, family, user.id(), account.getRolesVersion(), refresh.hash(), now, expires, device);
    return new SessionTokens(family, access, refresh, expires, user);
  }

  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS);
  }
}
