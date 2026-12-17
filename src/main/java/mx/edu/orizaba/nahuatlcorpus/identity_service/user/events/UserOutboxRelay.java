package mx.edu.orizaba.nahuatlcorpus.identity_service.user.events;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.events.JdbcUserOutbox.PendingEvent;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
public class UserOutboxRelay {
  private final JdbcUserOutbox outbox;
  private final Consumer<PendingEvent> publish;
  private final TransactionTemplate transactions;
  private final int batchSize;

  public UserOutboxRelay(
      JdbcUserOutbox outbox,
      Consumer<PendingEvent> publish,
      TransactionTemplate transactions,
      int batchSize) {
    if (batchSize < 1 || batchSize > 1000) {
      throw new IllegalArgumentException("Kafka batch size must be between 1 and 1000");
    }
    this.outbox = outbox;
    this.publish = publish;
    this.transactions = transactions;
    this.batchSize = batchSize;
  }

  @Scheduled(fixedDelayString = "${identity.kafka.interval:2s}")
  public void publishBatch() {
    List<Long> sequences = new ArrayList<>();
    try {
      transactions.executeWithoutResult(status -> {
        if (!outbox.tryAcquireRelay()) {
          return;
        }
        var events = outbox.unpublished(batchSize);
        if (events.isEmpty()) {
          return;
        }
        events.forEach(event -> sequences.add(event.seq()));
        events.forEach(publish);
        outbox.markPublished(sequences);
      });
    } catch (RuntimeException failure) {
      log.warn("User outbox batch failed: count={} firstSeq={} lastSeq={}", sequences.size(),
          sequences.isEmpty() ? null : sequences.getFirst(),
          sequences.isEmpty() ? null : sequences.getLast());
      return;
    }
    if (!sequences.isEmpty()) {
      log.info("User outbox batch published: count={} firstSeq={} lastSeq={}", sequences.size(),
          sequences.getFirst(), sequences.getLast());
    }
  }
}
