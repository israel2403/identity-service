package mx.edu.orizaba.nahuatlcorpus.identity_service.user.events;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.events.JdbcUserOutbox.PendingEvent;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerRecord;
import tools.jackson.databind.ObjectMapper;

class KafkaUserPublisher {
  private final Producer<String, String> producer;
  private final ObjectMapper json;
  private final String topic;
  private final String notificationTopic;

  KafkaUserPublisher(Producer<String, String> producer, ObjectMapper json, String topic) {
    this(producer, json, topic, null);
  }

  KafkaUserPublisher(Producer<String, String> producer, ObjectMapper json, String topic, String notificationTopic) {
    this.producer = producer;
    this.json = json;
    this.topic = topic;
    this.notificationTopic = notificationTopic;
  }

  void publish(PendingEvent event) {
    String id = event.eventId().toString();
    var envelope = json.createObjectNode();
    envelope.put("eventId", id);
    envelope.put("type", event.type());
    envelope.put("version", 1);
    envelope.put("occurredAt", event.occurredAt().toString());
    envelope.set("data", event.data());

    String target = JdbcUserOutbox.NOTIFICATIONS.equals(event.stream()) ? notificationTopic : topic;
    if (target == null) {
      throw new IllegalStateException("No topic for outbox stream");
    }
    var record = new ProducerRecord<>(target, event.userId().toString(), envelope.toString());
    record.headers().add("eventId", id.getBytes(StandardCharsets.UTF_8));
    record.headers().add("type", event.type().getBytes(StandardCharsets.UTF_8));
    try {
      producer.send(record).get();
    } catch (InterruptedException failure) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Kafka publish interrupted");
    } catch (ExecutionException failure) {
      throw new IllegalStateException("Kafka publish failed");
    }
  }
}
