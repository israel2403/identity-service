package mx.edu.orizaba.nahuatlcorpus.identity_service.device;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.security.TokenIssuer;
import mx.edu.orizaba.nahuatlcorpus.identity_service.session.LoginRateLimiter;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccount;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountRepository;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class UploadGrantServiceTest {
  private static final Instant NOW = Instant.parse("2026-12-19T20:00:00Z");
  private static final Instant RELEASED = NOW.minus(Duration.ofDays(3));
  private final UUID user = UUID.randomUUID();
  private final UUID phone = UUID.randomUUID();
  private final KeyPair keys = keys();
  private final DeviceStore devices = mock(DeviceStore.class);
  private final UserAccountRepository accounts = mock(UserAccountRepository.class);
  private final UserAccount account = mock(UserAccount.class);
  private final TokenIssuer tokens = mock(TokenIssuer.class);
  private final LoginRateLimiter limiter = mock(LoginRateLimiter.class);
  private final LoginRateLimiter.Attempt attempt = mock(LoginRateLimiter.Attempt.class);
  private final UploadGrantService service =
      new UploadGrantService(devices, accounts, tokens, limiter, Clock.fixed(NOW, ZoneOffset.UTC));
  private final TokenIssuer.AccessToken token = new TokenIssuer.AccessToken("t", NOW.plusSeconds(900));

  @BeforeEach
  void setup() {
    when(limiter.begin(any(), any())).thenReturn(attempt);
    when(accounts.findById(user)).thenReturn(Optional.of(account));
    when(account.getStatus()).thenReturn(UserStatus.ACTIVE);
    when(account.getFullname()).thenReturn("Ana López");
    when(tokens.issueUpload(user, "Ana López", phone, RELEASED)).thenReturn(token);
  }

  @Test
  void aFreedPhoneMayOnlySendWhatItRecordedBeforeItWasFreed() {
    freed(RELEASED.plus(Duration.ofDays(90)));
    var grant = service.grant(request(NOW, sign(NOW)), "10.0.0.1");
    assertEquals(token, grant.token());
    assertEquals(RELEASED, grant.recordedBefore());
    verify(limiter).begin("upload-grant:" + phone, "10.0.0.1");
    verify(attempt, never()).failed();
  }

  @Test
  void aForgedOrStaleProofCountsAsAFailedAttempt() {
    freed(RELEASED.plus(Duration.ofDays(90)));
    Instant stale = NOW.minus(Duration.ofMinutes(11));
    assertCode(ErrorCode.INVALID_CREDENTIALS, request(stale, sign(stale)));
    assertCode(ErrorCode.INVALID_CREDENTIALS,
        new UploadGrantService.Request(user, phone, NOW.toString(), NOW, sign(NOW.minusSeconds(1))));
    verify(attempt, times(2)).failed();
    verify(tokens, never()).issueUpload(any(), any(), any(), any());
  }

  @Test
  void aDisabledAccountOrUnknownPhoneLooksTheSame() {
    freed(RELEASED.plus(Duration.ofDays(90)));
    when(account.getStatus()).thenReturn(UserStatus.DISABLED);
    assertCode(ErrorCode.INVALID_CREDENTIALS, request(NOW, sign(NOW)));
    when(devices.forGrant(phone, user)).thenReturn(Optional.empty());
    when(account.getStatus()).thenReturn(UserStatus.ACTIVE);
    assertCode(ErrorCode.INVALID_CREDENTIALS, request(NOW, sign(NOW)));
  }

  @Test
  void theGenuinePhoneLearnsWhyItCannotSend() {
    when(devices.forGrant(phone, user)).thenReturn(Optional.of(
        new DeviceStore.GrantDevice(UUID.randomUUID(), publicKey(), null, null)));
    assertCode(ErrorCode.INVALID_STATE_TRANSITION, request(NOW, sign(NOW)));
    freed(NOW);
    assertCode(ErrorCode.UPLOAD_PERIOD_ENDED, request(NOW, sign(NOW)));
    verify(attempt, never()).failed();
  }

  private void freed(Instant until) {
    when(devices.forGrant(phone, user)).thenReturn(Optional.of(
        new DeviceStore.GrantDevice(UUID.randomUUID(), publicKey(), RELEASED, until)));
  }

  private void assertCode(ErrorCode code, UploadGrantService.Request request) {
    var failure = assertThrows(JsonApiFailure.class, () -> service.grant(request, "10.0.0.1"));
    assertEquals(code, failure.code());
  }

  private UploadGrantService.Request request(Instant signedAt, String proof) {
    return new UploadGrantService.Request(user, phone, signedAt.toString(), signedAt, proof);
  }

  private String sign(Instant signedAt) {
    try {
      var signature = Signature.getInstance("SHA256withECDSA");
      signature.initSign(keys.getPrivate());
      signature.update(String.join("\n", UploadGrantService.PURPOSE, user.toString(), phone.toString(),
          signedAt.toString()).getBytes(StandardCharsets.UTF_8));
      return Base64.getEncoder().encodeToString(signature.sign());
    } catch (Exception failure) {
      throw new IllegalStateException(failure);
    }
  }

  private String publicKey() {
    return Base64.getEncoder().encodeToString(keys.getPublic().getEncoded());
  }

  private static KeyPair keys() {
    try {
      var generator = KeyPairGenerator.getInstance("EC");
      generator.initialize(new ECGenParameterSpec("secp256r1"));
      return generator.generateKeyPair();
    } catch (Exception failure) {
      throw new IllegalStateException(failure);
    }
  }
}
