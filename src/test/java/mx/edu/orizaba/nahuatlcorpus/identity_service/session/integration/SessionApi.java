package mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiMedia;
import mx.edu.orizaba.nahuatlcorpus.identity_service.security.SigningKeyFixture;
import org.springframework.test.context.DynamicPropertyRegistry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class SessionApi {
  static final String SESSIONS = "/api/v1/sessions";
  static final String REFRESH = SESSIONS + "/refresh";
  static final String LOGOUT = SESSIONS + "/current";
  static final String ME = "/api/v1/users/me";
  static final String PASSWORD = "Synthetic session test password";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private SessionApi() {}

  static void keys(DynamicPropertyRegistry registry) {
    var directory = Path.of(System.getProperty("java.io.tmpdir"));
    try {
      var active = SigningKeyFixture.create(directory, "session-active");
      var previous = SigningKeyFixture.create(directory, "session-previous");
      registry.add("identity.jwt.private-key-location", active::privateLocation);
      registry.add("identity.jwt.previous-public-key-location", previous::publicLocation);
    } catch (Exception failure) {
      throw new IllegalStateException("Unable to create test signing keys", failure);
    }
  }

  static String accountEmail() {
    return UUID.randomUUID() + "@example.invalid";
  }

  static String login(String email, String password) {
    return document("sessions", Map.of("email", email, "password", password));
  }

  static String refresh(String token) {
    return document("sessions", Map.of("refreshToken", token));
  }

  static String document(String type, Map<String, ?> attributes) {
    return JSON.writeValueAsString(Map.of("data", Map.of("type", type, "attributes", attributes)));
  }

  /** Any JSON:API document, for resources other than sessions. */
  static String json(Map<String, ?> document) {
    return JSON.writeValueAsString(document);
  }

  static HttpResponse<String> send(int port, String method, String path, String access, String body)
      throws Exception {
    return send(port, method, path, access, body, JsonApiMedia.JSON_API, JsonApiMedia.JSON_API);
  }

  static HttpResponse<String> send(
      int port, String method, String path, String access, String body, String contentType, String accept)
      throws Exception {
    var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .timeout(Duration.ofSeconds(10)).header("Accept", accept);
    if (access != null) {
      request.header("Authorization", "Bearer " + access);
    }
    if (body != null) {
      request.header("Content-Type", contentType);
    }
    request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
        : HttpRequest.BodyPublishers.ofString(body));
    try (var client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }

  static JsonNode body(HttpResponse<String> response) {
    return JSON.readTree(response.body());
  }

  static void assertError(HttpResponse<String> response, ErrorCode code) {
    assertEquals(code.status(), response.statusCode());
    assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith(JsonApiMedia.JSON_API));
    var document = body(response);
    assertFalse(document.has("data"));
    assertEquals("1.1", document.at("/jsonapi/version").stringValue());
    var error = document.at("/errors/0");
    UUID.fromString(error.path("id").stringValue());
    assertEquals(code.name(), error.path("code").stringValue());
    assertEquals(code.title(), error.path("title").stringValue());
    assertEquals(Integer.toString(code.status()), error.path("status").stringValue());
  }

  static String access(HttpResponse<String> response) {
    return body(response).at("/data/attributes/accessToken").stringValue();
  }

  static String refreshValue(HttpResponse<String> response) {
    return body(response).at("/data/attributes/refreshToken").stringValue();
  }
}
