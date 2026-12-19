package mx.edu.orizaba.nahuatlcorpus.identity_service.user.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.UUID;
import org.apache.kafka.clients.producer.MockProducer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class KafkaUserPublisherTest {
  private final JsonMapper json = JsonMapper.builder().build();
  private final MockProducer<String, String> producer =
      new MockProducer<>(true, null, new StringSerializer(), new StringSerializer());
  private final UUID user = UUID.randomUUID();

  @Test
  void accountEventsAndNotificationRequestsGoToTheirOwnTopicsKeyedByTheUser() {
    var publisher = new KafkaUserPublisher(producer, json, "identity.users", "notifications.requested");
    publisher.publish(event(JdbcUserOutbox.USERS, "UserUpdated"));
    publisher.publish(event(JdbcUserOutbox.NOTIFICATIONS, "NotificationRequested"));

    var sent = producer.history();
    assertEquals("identity.users", sent.get(0).topic());
    assertEquals("notifications.requested", sent.get(1).topic());
    assertEquals(user.toString(), sent.get(1).key());
    var envelope = json.readTree(sent.get(1).value());
    assertEquals("NotificationRequested", envelope.path("type").stringValue());
    assertEquals(1, envelope.path("version").intValue());
    assertEquals("A1", envelope.at("/data/rule").stringValue());
  }

  @Test
  void aNotificationWithoutItsTopicIsNotSentToTheAccountTopic() {
    var publisher = new KafkaUserPublisher(producer, json, "identity.users");
    assertThrows(IllegalStateException.class,
        () -> publisher.publish(event(JdbcUserOutbox.NOTIFICATIONS, "NotificationRequested")));
    assertTrue(producer.history().isEmpty());
  }

  private JdbcUserOutbox.PendingEvent event(String stream, String type) {
    var data = json.createObjectNode().put("userId", user.toString()).put("rule", "A1");
    return new JdbcUserOutbox.PendingEvent(1, UUID.randomUUID(), type, user, data, Instant.now(), stream);
  }
}
