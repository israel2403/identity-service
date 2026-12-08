package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import org.junit.jupiter.api.Test;

class LoginRateLimiterTest {
  private static final String EMAIL = "fixture@example.invalid";
  private static final String ADDRESS = "192.0.2.10";

  @Test
  void limitsFailedAttemptsByEmailAndAddressUntilWindowExpires() {
    var clock = new MutableClock();
    var limiter = new LocalLoginRateLimiter(clock);
    for (int i = 0; i < 10; i++) {
      try (var attempt = limiter.begin(EMAIL, ADDRESS)) {
        attempt.failed();
      }
    }
    clock.now = clock.now.plusMillis(250);
    var limit = assertThrows(JsonApiFailure.class, () -> limiter.begin(EMAIL, ADDRESS));
    assertEquals(ErrorCode.TOO_MANY_LOGIN_ATTEMPTS, limit.code());
    assertEquals(900L, limit.retryAfter());
    limiter.begin(EMAIL, "192.0.2.11").close();
    limiter.begin("another@example.invalid", ADDRESS).close();
    clock.now = clock.now.plusSeconds(900);
    limiter.begin(EMAIL, ADDRESS).close();
  }

  @Test
  void reservesCapacityBeforeComputingHashesAndDoesNotCountSuccesses() {
    var limiter = new LocalLoginRateLimiter(new MutableClock());
    var pending = new ArrayList<LoginRateLimiter.Attempt>();
    for (int i = 0; i < 10; i++) {
      pending.add(limiter.begin(EMAIL, ADDRESS));
    }
    assertEquals(1L, assertThrows(JsonApiFailure.class, () -> limiter.begin(EMAIL, ADDRESS)).retryAfter());
    pending.forEach(LoginRateLimiter.Attempt::close);
    for (int i = 0; i < 11; i++) {
      limiter.begin(EMAIL, ADDRESS).close();
    }
  }

  @Test
  void throttlesAnAddressSprayingManyEmailsWithoutBlockingAnotherAddress() {
    var clock = new MutableClock();
    var limiter = new LocalLoginRateLimiter(clock);
    for (int i = 0; i < 50; i++) {
      fail(limiter, "spray-" + i + "@example.invalid", ADDRESS);
    }
    var limited = assertThrows(JsonApiFailure.class, () -> limiter.begin(EMAIL, ADDRESS));
    assertEquals(ErrorCode.TOO_MANY_LOGIN_ATTEMPTS, limited.code());
    assertEquals(900L, limited.retryAfter());
    limiter.begin(EMAIL, "192.0.2.11").close();

    clock.now = clock.now.plusSeconds(900);
    limiter.begin(EMAIL, ADDRESS).close();
  }

  @Test
  void evictsLeastRecentlyUsedBucketWithoutLockingOutNewClients() {
    var limiter = new LocalLoginRateLimiter(new MutableClock());
    for (int i = 0; i < 10; i++) {
      fail(limiter, "old@example.invalid", ADDRESS);
      fail(limiter, EMAIL, ADDRESS);
    }
    for (int i = 0; i < 4094; i++) {
      fail(limiter, "spray@example.invalid", "198.18." + i / 256 + "." + i % 256);
    }

    // A check touches the bucket, so the other key for this address is now eldest.
    assertThrows(JsonApiFailure.class, () -> limiter.begin(EMAIL, ADDRESS));
    limiter.begin("new@example.invalid", "192.0.2.11").close();
    assertThrows(JsonApiFailure.class, () -> limiter.begin(EMAIL, ADDRESS));
    limiter.begin("old@example.invalid", ADDRESS).close();
  }

  private static void fail(LocalLoginRateLimiter limiter, String email, String address) {
    try (var attempt = limiter.begin(email, address)) {
      attempt.failed();
    }
  }

  private static final class MutableClock extends Clock {
    private Instant now = Instant.parse("2026-12-08T12:00:00Z");

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneOffset getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return Clock.fixed(now, zone);
    }
  }
}
