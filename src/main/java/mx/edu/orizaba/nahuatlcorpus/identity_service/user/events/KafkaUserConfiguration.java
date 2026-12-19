package mx.edu.orizaba.nahuatlcorpus.identity_service.user.events;

import java.util.Map;
import java.util.Set;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "identity.kafka", name = "enabled", havingValue = "true")
class KafkaUserConfiguration {
  @Bean(destroyMethod = "close")
  KafkaProducer<String, String> userEventProducer(
      @Value("${identity.kafka.bootstrap}") String bootstrap,
      @Value("${identity.kafka.username}") String username,
      @Value("${identity.kafka.password}") String password,
      @Value("${identity.kafka.ca-path}") String caPath) {
    if (bootstrap.isBlank() || username.isBlank() || password.isBlank() || caPath.isBlank()) {
      throw new IllegalArgumentException("Kafka bootstrap, credentials and CA path are required");
    }
    return new KafkaProducer<>(Map.ofEntries(
        Map.entry("bootstrap.servers", bootstrap),
        Map.entry("security.protocol", "SASL_SSL"),
        Map.entry("sasl.mechanism", "SCRAM-SHA-512"),
        Map.entry("sasl.jaas.config",
            "org.apache.kafka.common.security.scram.ScramLoginModule required "
                + "username=" + quote(username) + " password=" + quote(password) + ";"),
        Map.entry("ssl.truststore.type", "PEM"),
        Map.entry("ssl.truststore.location", caPath),
        Map.entry("enable.idempotence", true),
        Map.entry("acks", "all"),
        Map.entry("max.in.flight.requests.per.connection", 5),
        Map.entry("max.block.ms", 10_000),
        Map.entry("request.timeout.ms", 10_000),
        Map.entry("delivery.timeout.ms", 30_000)),
        new StringSerializer(), new StringSerializer());
  }

  @Bean
  UserOutboxRelay userOutboxRelay(
      JdbcUserOutbox outbox,
      KafkaProducer<String, String> producer,
      ObjectMapper json,
      PlatformTransactionManager manager,
      @Value("${identity.kafka.topic:identity.users}") String topic,
      @Value("${identity.kafka.batch-size:100}") int batchSize,
      @Value("${identity.kafka.notifications-enabled:false}") boolean notifications,
      @Value("${identity.kafka.notification-topic:notifications.requested}") String notificationTopic) {
    var publisher = new KafkaUserPublisher(producer, json, topic, notificationTopic);
    var streams = notifications ? Set.of(JdbcUserOutbox.USERS, JdbcUserOutbox.NOTIFICATIONS) : Set.of(JdbcUserOutbox.USERS);
    return new UserOutboxRelay(outbox, publisher::publish, new TransactionTemplate(manager), batchSize, streams);
  }

  private static String quote(String value) {
    return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }
}
