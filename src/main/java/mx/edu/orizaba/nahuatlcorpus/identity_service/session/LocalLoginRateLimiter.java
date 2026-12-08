package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class LocalLoginRateLimiter implements LoginRateLimiter {
  private static final Duration WINDOW = Duration.ofMinutes(15);
  private static final int MAX_FAILURES = 10;
  private static final int MAX_BUCKETS = 4096;

  private final Clock clock;
  private final Map<Key, Bucket> buckets = new HashMap<>();

  @Override
  public synchronized Attempt begin(String email, String address) {
    var key = new Key(email, address);
    Instant now = clock.instant();
    var bucket = buckets.get(key);
    if (bucket == null) {
      if (buckets.size() >= MAX_BUCKETS) {
        buckets.values().removeIf(entry -> {
          entry.prune(now);
          return entry.empty();
        });
        if (buckets.size() >= MAX_BUCKETS) {
          throw limited(WINDOW);
        }
      }
      bucket = new Bucket();
      buckets.put(key, bucket);
    }
    bucket.prune(now);
    if (bucket.pending + bucket.failures.size() >= MAX_FAILURES) {
      var oldest = bucket.failures.peekFirst();
      throw limited(oldest == null ? Duration.ofSeconds(1) : Duration.between(now, oldest.plus(WINDOW)));
    }
    bucket.pending++;
    return new Reservation(key, bucket);
  }

  private static JsonApiFailure limited(Duration wait) {
    long seconds = wait.getSeconds() + (wait.getNano() == 0 ? 0 : 1);
    return JsonApiFailure.retryLater(ErrorCode.TOO_MANY_LOGIN_ATTEMPTS, Math.max(1, seconds));
  }

  private record Key(String email, String address) {}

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
    private final Bucket bucket;
    private boolean failed;
    private boolean closed;

    Reservation(Key key, Bucket bucket) {
      this.key = key;
      this.bucket = bucket;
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
        bucket.pending--;
        if (failed) {
          bucket.failures.addLast(clock.instant());
        } else if (bucket.empty()) {
          buckets.remove(key);
        }
      }
    }
  }
}
