package mx.edu.orizaba.nahuatlcorpus.identity_service;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// Spring Boot tests turn metrics export off unless a test asks for it.
@AutoConfigureMetrics
@Testcontainers
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class IdentityServiceIT {

  @Container @ServiceConnection
  static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

  @Autowired JdbcTemplate jdbc;

  @LocalServerPort int port;

  @Test
  void connectsToPostgresAndAppliesMigrations() {
    assertThat(jdbc.queryForObject("SELECT 1", Integer.class)).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = true", Integer.class))
        .isEqualTo(8);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name = 'identity_service'",
                Integer.class))
        .isEqualTo(1);
  }

  @Test
  void exposesHealthWhenDatabaseIsAvailable() throws Exception {
    HttpResponse<String> response = get("/actuator/health");
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"status\":\"UP\"");
  }

  @Test
  void rejectsUnauthenticatedProtectedRequests() throws Exception {
    assertThat(get("/private").statusCode()).isEqualTo(401);
  }

  @Test
  void exposesPrometheusWithoutOpeningOtherActuatorEndpoints() throws Exception {
    String prefix = "/actuator/";
    String requestSpecificPath = prefix + "private-fixture-segment";
    assertThat(get(prefix + "health").statusCode()).isEqualTo(200);
    assertThat(get(requestSpecificPath).statusCode()).isEqualTo(401);
    assertThat(get(prefix + "env").statusCode()).isEqualTo(401);
    assertThat(request("POST", prefix + "prometheus", "*/*").statusCode()).isEqualTo(401);

    HttpResponse<String> scrape = request("GET", prefix + "prometheus", "text/plain");
    assertThat(scrape.statusCode()).isEqualTo(200);
    assertThat(scrape.headers().firstValue("Content-Type")).hasValueSatisfying(
        type -> assertThat(type).startsWith("text/plain"));
    assertThat(scrape.body())
        .contains("jvm_", "http_server_requests")
        .doesNotContain("private-fixture-segment");
  }

  private HttpResponse<String> get(String path) throws Exception {
    return request("GET", path, "application/json");
  }

  private HttpResponse<String> request(String method, String path, String accept) throws Exception {
    return HttpClient.newHttpClient()
        .send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Accept", accept)
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.ofString());
  }
}
