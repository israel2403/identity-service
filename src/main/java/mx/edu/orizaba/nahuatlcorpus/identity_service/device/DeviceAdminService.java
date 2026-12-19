package mx.edu.orizaba.nahuatlcorpus.identity_service.device;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.security.CurrentUser;
import mx.edu.orizaba.nahuatlcorpus.identity_service.session.RefreshTokenStore;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountRepository;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.events.JdbcUserOutbox;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** An account's phones, and the ADMIN release of a lost, broken or stolen one. */
@Service
@RequiredArgsConstructor
public class DeviceAdminService {
  private final DeviceStore devices;
  private final RefreshTokenStore tokens;
  private final UserAccountRepository accounts;
  private final JdbcUserOutbox outbox;
  private final ObjectMapper json;
  private final Clock clock;

  /** ADMIN sees anyone's phones; everyone else only their own. Others' are reported as not found. */
  @Transactional(readOnly = true)
  public List<DeviceView> list(CurrentUser actor, UUID user) {
    if (!actor.admin() && !user.equals(actor.id())) {
      throw new JsonApiFailure(ErrorCode.RESOURCE_NOT_FOUND);
    }
    if (accounts.findById(user).isEmpty()) {
      throw new JsonApiFailure(ErrorCode.RESOURCE_NOT_FOUND);
    }
    return devices.list(user, now());
  }

  /**
   * Signs the phone out for good and lets the account sign in on another one. The phone's sessions end,
   * the release is recorded with who did it and why, and the account's owner is notified.
   */
  @Transactional
  public DeviceView release(CurrentUser actor, UUID device, String note) {
    return release(actor, device, note, true);
  }

  /** [keepUploads] false for a stolen phone: what it holds can no longer be sent. */
  @Transactional
  public DeviceView release(CurrentUser actor, UUID device, String note, boolean keepUploads) {
    if (!actor.admin()) {
      throw new JsonApiFailure(ErrorCode.INSUFFICIENT_ROLE);
    }
    UUID owner = devices.owner(device).orElseThrow(() -> new JsonApiFailure(ErrorCode.RESOURCE_NOT_FOUND));
    // Same lock as sign-in, refresh and sign-out, so a release can't interleave with them.
    accounts.lockById(owner).orElseThrow(() -> new JsonApiFailure(ErrorCode.RESOURCE_NOT_FOUND));
    Instant now = now();
    var before = devices.view(device, now).orElseThrow(() -> new JsonApiFailure(ErrorCode.RESOURCE_NOT_FOUND));
    tokens.revokeDevice(device, now);
    var release = devices.release(device, DeviceStore.ReleaseReason.ADMIN, actor.id(), note, keepUploads, now)
        .orElseThrow(() -> new JsonApiFailure(ErrorCode.INVALID_STATE_TRANSITION));
    outbox.appendNotification(owner, notification(owner, release, before.name()), now);
    return devices.view(device, now).orElseThrow();
  }

  private JsonNode notification(UUID owner, UUID release, String deviceName) {
    var request = json.createObjectNode();
    request.put("userId", owner.toString());
    request.put("rule", "A1");
    request.put("dedupKey", "device-release:" + release);
    request.put("title", "Se cerró tu sesión en un teléfono");
    request.put("body", "Un administrador cerró tu sesión de Tepetl en " + deviceName
        + ". Ya puedes iniciar sesión en otro teléfono.");
    request.put("deepLink", "tepetl://inicio");
    return request;
  }

  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS);
  }
}
