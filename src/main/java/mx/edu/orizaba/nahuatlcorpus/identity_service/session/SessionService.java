package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import lombok.RequiredArgsConstructor;
import mx.edu.orizaba.nahuatlcorpus.identity_service.device.DeviceLogin;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.RegistrationValidator;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class SessionService {
  private final LoginAuthenticator authenticator;
  private final LoginRateLimiter limiter;
  private final RefreshTokenService refreshTokens;

  SessionTokens login(String email, String password, String address) {
    return login(email, password, address, null);
  }

  /** [device] is null for logins that don't name a phone (older app versions). */
  SessionTokens login(String email, String password, String address, DeviceLogin device) {
    var canonicalEmail = RegistrationValidator.normalizeEmail(email);
    try (var attempt = limiter.begin(canonicalEmail, address)) {
      // Oversized and malformed passwords cannot match a registered account. Still perform
      // a dummy hash check so rejected login attempts take the same verification path.
      boolean validSize = password.codePointCount(0, password.length()) <= 128
          && RegistrationValidator.wellFormed(password);
      var user = validSize
          ? authenticator.authenticate(canonicalEmail, password)
          : authenticator.authenticate(null, "");
      if (user.isEmpty()) {
        attempt.failed();
        throw new JsonApiFailure(ErrorCode.INVALID_CREDENTIALS);
      }
      try {
        return refreshTokens.start(user.get(), device, email);
      } catch (JsonApiFailure failure) {
        // A wrong release code counts like a wrong password, so codes can't be guessed.
        if (RefreshTokenService.RELEASE_CODE_POINTER.equals(failure.sourceValue())) {
          attempt.failed();
        }
        throw failure;
      }
    }
  }
}
