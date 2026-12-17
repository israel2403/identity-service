package mx.edu.orizaba.nahuatlcorpus.identity_service.user.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.security.CurrentUser;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountWriter;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserService;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.integration.RegistrationApiTestConfiguration;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@ActiveProfiles("test")
@Import({RegistrationApiTestConfiguration.class, UserOutboxRelayIT.SeedConfiguration.class})
class UserOutboxRelayIT {
  private static final String TOPIC = "identity.users";
  private static final UUID EXISTING = UUID.fromString("861d36dd-88ff-4e42-8d67-2710c94468fd");

  @Autowired UserAccountWriter writer;
  @Autowired UserService users;
  @Autowired JdbcUserOutbox outbox;
  @Autowired JdbcTemplate jdbc;
  @Autowired TransactionTemplate transactions;
  @Autowired ApplicationContext context;
  @Autowired ObjectMapper json;

  @Test
  void backfillsAndPublishesOrderedSnapshotsWithStableReplayIds() throws Exception {
    var backfill = outbox.unpublished(10).getFirst();
    assertEquals(EXISTING, backfill.userId());
    assertEquals("UserRegistered", backfill.type());
    assertEquals("Existing user", backfill.data().path("fullName").stringValue());
    assertEquals("SPECIALIST", backfill.data().at("/roles/0").stringValue());
    assertEquals("DISABLED", backfill.data().path("status").stringValue());
    assertEquals(Instant.parse("2026-01-01T00:00:00Z"),
        Instant.parse(backfill.data().path("createdAt").stringValue()));
    assertFalse(backfill.data().has("email"));
    assertFalse(backfill.data().has("password_hash"));

    var id = writer.create("New user", "new@example.invalid", "synthetic-hash").id();
    users.update(new CurrentUser(UUID.randomUUID(), true), id, 0,
        json.readTree("{\"roles\":[\"SPECIALIST\"]}"));
    var history = outbox.unpublished(10);
    assertEquals(List.of("UserRegistered", "UserRegistered", "UserUpdated"),
        history.stream().map(JdbcUserOutbox.PendingEvent::type).toList());
    assertEquals(List.of(EXISTING, id, id), history.stream().map(JdbcUserOutbox.PendingEvent::userId).toList());

    try (var kafka = new KafkaContainer("apache/kafka:4.0.0")) {
      kafka.start();
      verifyKafka(kafka.getBootstrapServers(), id, history);
    }
  }

  private void verifyKafka(String bootstrap, UUID id, List<JdbcUserOutbox.PendingEvent> history)
      throws Exception {
    try (var admin = Admin.create(Map.of("bootstrap.servers", bootstrap))) {
      admin.createTopics(List.of(new NewTopic(TOPIC, 3, (short) 1).configs(
          Map.of("cleanup.policy", "compact", "min.compaction.lag.ms", "600000")))).all().get();
    }
    try (var consumer = new KafkaConsumer<>(Map.of("bootstrap.servers", bootstrap,
        "group.id", "user-outbox-test", "auto.offset.reset", "earliest", "enable.auto.commit", false),
        new StringDeserializer(), new StringDeserializer());
        var producer = new KafkaProducer<>(Map.of("bootstrap.servers", bootstrap,
            "enable.idempotence", true, "acks", "all"), new StringSerializer(), new StringSerializer())) {
      consumer.subscribe(List.of(TOPIC));
      assertTrue(context.getBeansOfType(UserOutboxRelay.class).isEmpty());
      assertTrue(consumer.poll(Duration.ofSeconds(2)).isEmpty());

      var publisher = new KafkaUserPublisher(producer, json, TOPIC);
      var failAfterAck = new JdbcUserOutbox(jdbc, json) {
        @Override
        public void markPublished(List<Long> sequences) {
          super.markPublished(sequences);
          throw new IllegalStateException("Simulated rollback after broker acknowledgment");
        }
      };
      new UserOutboxRelay(failAfterAck, publisher::publish, transactions, 10).publishBatch();
      assertEquals(history, outbox.unpublished(10));
      new UserOutboxRelay(outbox, publisher::publish, transactions, 10).publishBatch();
      assertTrue(outbox.unpublished(10).isEmpty());

      var records = new ArrayList<ConsumerRecord<String, String>>();
      var deadline = Instant.now().plusSeconds(25);
      while (records.size() < 6 && Instant.now().isBefore(deadline)) {
        consumer.poll(Duration.ofMillis(500)).forEach(records::add);
      }
      assertEquals(6, records.size());
      var changes = records.stream().filter(record -> id.toString().equals(record.key())).toList();
      assertEquals(4, changes.size());
      assertEquals(1, changes.stream().map(ConsumerRecord::partition).distinct().count());
      for (int i = 0; i < changes.size(); i++) {
        var record = changes.get(i);
        var expected = history.get(1 + i % 2);
        var envelope = json.readTree(record.value());
        assertEquals(1, envelope.path("version").intValue());
        assertEquals(expected.occurredAt(), Instant.parse(envelope.path("occurredAt").stringValue()));
        assertEquals(expected.data(), envelope.path("data"));
        assertEquals(expected.eventId().toString(), envelope.path("eventId").stringValue());
        assertEquals(expected.type(), envelope.path("type").stringValue());
        for (String header : List.of("eventId", "type")) {
          assertEquals(envelope.path(header).stringValue(),
              new String(record.headers().lastHeader(header).value(), StandardCharsets.UTF_8));
        }
        assertEquals(i % 2, envelope.at("/data/version").intValue());
        assertEquals(i % 2 == 0 ? "CONTRIBUTOR" : "SPECIALIST",
            envelope.at("/data/roles/0").stringValue());
      }
    }
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class SeedConfiguration {
    @Bean
    FlywayMigrationStrategy seedBeforeBackfill() {
      return flyway -> {
        Flyway.configure().configuration(flyway.getConfiguration()).target("4").load().migrate();
        var jdbc = new JdbcTemplate(flyway.getConfiguration().getDataSource());
        jdbc.update("""
            INSERT INTO identity_service.user_accounts
                (id, fullname, email, password_hash, status, created_at, updated_at)
            VALUES (?, 'Existing user', 'existing@example.invalid', 'synthetic-hash',
                'DISABLED', '2026-01-01 01:00:00+01', '2026-01-02 01:00:00+01')
            """, EXISTING);
        jdbc.update("INSERT INTO identity_service.user_roles (user_id, role) VALUES (?, 'SPECIALIST')", EXISTING);
        flyway.migrate();
      };
    }

    @Bean
    TransactionTemplate relayTestTransactions(PlatformTransactionManager manager) {
      return new TransactionTemplate(manager);
    }
  }
}
