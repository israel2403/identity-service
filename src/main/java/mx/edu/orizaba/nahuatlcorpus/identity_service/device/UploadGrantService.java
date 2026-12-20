package mx.edu.orizaba.nahuatlcorpus.identity_service.device;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.security.TokenIssuer;
import mx.edu.orizaba.nahuatlcorpus.identity_service.session.LoginRateLimiter;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountRepository;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A freed phone asks for a short upload token by signing with its key. Until the phone's identity and
 * proof check out, every failure is the same 401, so the endpoint reveals nothing about accounts or
 * phones. After that, the phone learns why it can't send (still signed in, or the 90 days ended).
 */
@Service
@RequiredArgsConstructor
public class UploadGrantService {
  public static final String PURPOSE = "tepetl-upload-grant";

  private final DeviceStore devices;
  private final UserAccountRepository accounts;
  private final TokenIssuer tokens;
  private final LoginRateLimiter limiter;
  private final Clock clock;

  public record Request(UUID user, UUID deviceUid, String signedAt, Instant signedAtInstant, String proof) {
    byte[] message() {
      return String.join("\n", PURPOSE, user.toString(), deviceUid.toString(), signedAt)
          .getBytes(StandardCharsets.UTF_8);
    }
  }

  public record Grant(TokenIssuer.AccessToken token, Instant recordedBefore, Instant uploadsUntil) {}

  @Transactional
  public Grant grant(Request request, String address) {
    try (var attempt = limiter.begin("upload-grant:" + request.deviceUid(), address)) {
      Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
      var device = devices.forGrant(request.deviceUid(), request.user());
      var account = accounts.findById(request.user());
      var key = device.flatMap(found -> DeviceKeys.parse(found.publicKey()));
      boolean genuine = key.isPresent()
          && DeviceKeys.verify(key.get(), request.message(), request.proof())
          && Duration.between(request.signedAtInstant(), now).abs().compareTo(DevicePolicy.CLOCK_TOLERANCE) <= 0;
      if (!genuine || account.isEmpty() || account.get().getStatus() != UserStatus.ACTIVE) {
        attempt.failed();
        throw new JsonApiFailure(ErrorCode.INVALID_CREDENTIALS);
      }
      var phone = device.get();
      if (phone.releasedAt() == null) {
        // Still the account's phone: it signs in again instead (always allowed for the same phone).
        throw new JsonApiFailure(ErrorCode.INVALID_STATE_TRANSITION);
      }
      if (!now.isBefore(phone.uploadsUntil())) {
        throw new JsonApiFailure(ErrorCode.UPLOAD_PERIOD_ENDED);
      }
      return new Grant(tokens.issueUpload(request.user(), account.get().getFullname(), request.deviceUid(),
          phone.releasedAt()),
          phone.releasedAt(), phone.uploadsUntil());
    }
  }
}
