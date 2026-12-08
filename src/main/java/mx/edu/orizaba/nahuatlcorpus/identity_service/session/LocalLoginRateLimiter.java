package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class LocalLoginRateLimiter implements LoginRateLimiter {
  private static final Duration WINDOW = Duration.ofMinutes(15);
  private static final int EMAIL_ADDRESS_LIMIT = 10;
  private static final int ADDRESS_LIMIT = 50;
  private static final int MAX_BUCKETS = 4096;

  private final Clock clock;
  private final Buckets<Key> emailAddresses = new Buckets<>();
  private final Buckets<String> addresses = new Buckets<>();

  @Override
  public synchronized Attempt begin(String email, String address) {
    Instant now = clock.instant();
    var key = new Key(email, address);
    var addressBucket = addresses.check(address, ADDRESS_LIMIT, now);
    var emailBucket = emailAddresses.check(key, EMAIL_ADDRESS_LIMIT, now);
    return new Reservation(
        key, address,
        emailAddresses.reserve(key, emailBucket, now),
        addresses.reserve(address, addressBucket, now));
  }

  private static JsonApiFailure limited(Duration wait) {
    long seconds = wait.getSeconds() + (wait.getNano() == 0 ? 0 : 1);
    return JsonApiFailure.retryLater(ErrorCode.TOO_MANY_LOGIN_ATTEMPTS, Math.max(1, seconds));
  }

  private record Key(String email, String address) {}

  private static final class Buckets<K> {
    private final Map<K, Bucket> entries = new LinkedHashMap<>(16, 0.75f, true);

    Bucket check(K key, int limit, Instant now) {
      var bucket = entries.get(key);
      if (bucket != null) {
        bucket.prune(now);
        if (bucket.pending + bucket.failures.size() >= limit) {
          var oldest = bucket.failures.peekFirst();
          throw limited(oldest == null ? Duration.ofSeconds(1) : Duration.between(now, oldest.plus(WINDOW)));
        }
      }
      return bucket;
    }

    Bucket reserve(K key, Bucket bucket, Instant now) {
      if (bucket == null) {
        if (entries.size() >= MAX_BUCKETS) {
          evict(now);
        }
        bucket = new Bucket();
        entries.put(key, bucket);
      }
      bucket.pending++;
      return bucket;
    }

    private void evict(Instant now) {
      K eldest = null;
      K idle = null;
      for (var entry : entries.entrySet()) {
        if (eldest == null) {
          eldest = entry.getKey();
        }
        var bucket = entry.getValue();
        bucket.prune(now);
        if (bucket.empty()) {
          entries.remove(entry.getKey());
          return;
        }
        if (idle == null && bucket.pending == 0) {
          idle = entry.getKey();
        }
      }
      // Prefer an idle bucket, but a saturated cache must always admit a new key.
      entries.remove(idle == null ? eldest : idle);
    }

    void release(K key, Bucket bucket, boolean failed, Instant now) {
      bucket.pending--;
      if (failed) {
        bucket.failures.addLast(now);
      } else if (bucket.empty()) {
        entries.remove(key, bucket);
      }
    }
  }

  private static final class Bucket {
    private final ArrayDeque<Instant> failures = new ArrayDeque<>();
    private int pending;

    void prune(Instant now) {
      Instant boundary = now.minus(WINDOW);
      while (!failures.isEmpty() && !failures.getFirst().isAfter(boundary)) {
        failures.removeFirst();
      }
    }

    boolean empty() {
      return failures.isEmpty() && pending == 0;
    }
  }

  private final class Reservation implements Attempt {
    private final Key key;
    private final String address;
    private final Bucket emailBucket;
    private final Bucket addressBucket;
    private boolean failed;
    private boolean closed;

    Reservation(Key key, String address, Bucket emailBucket, Bucket addressBucket) {
      this.key = key;
      this.address = address;
      this.emailBucket = emailBucket;
      this.addressBucket = addressBucket;
    }

    @Override
    public void failed() {
      failed = true;
    }

    @Override
    public void close() {
      synchronized (LocalLoginRateLimiter.this) {
        if (closed) {
          return;
        }
        closed = true;
        Instant now = clock.instant();
        emailAddresses.release(key, emailBucket, failed, now);
        addresses.release(address, addressBucket, failed, now);
      }
    }
  }
}
