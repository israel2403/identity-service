package mx.edu.orizaba.nahuatlcorpus.identity_service.user.adminapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiMedia;
import mx.edu.orizaba.nahuatlcorpus.identity_service.security.TestJwt;
import org.springframework.test.context.DynamicPropertyRegistry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class AdminApiSupport {
  static final String USERS = "/api/v1/users";
  private static final TestJwt JWT = new TestJwt();
  private static final String KEY_LOCATION = JWT.publicKeyLocation();
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private AdminApiSupport() {}

  static void configureKey(DynamicPropertyRegistry registry) {
    registry.add("identity.jwt.public-key-location", () -> KEY_LOCATION);
  }

  static TestJwt jwt() {
    return JWT;
  }

  static JsonNode json(HttpResponse<String> response) {
    return JSON.readTree(response.body());
  }

  static String resource(Map<String, ?> attributes) {
    return JSON.writeValueAsString(Map.of("data", Map.of("type", "users", "attributes", attributes)));
  }

  static String patch(UUID id, int version, Map<String, ?> attributes) {
    return JSON.writeValueAsString(Map.of("data", Map.of("type", "users", "id", id.toString(),
        "meta", Map.of("version", version), "attributes", attributes)));
  }

  static HttpResponse<String> send(int port, String method, String path, String jwt, String body)
      throws Exception {
    return send(port, method, path, jwt, body, JsonApiMedia.JSON_API, JsonApiMedia.JSON_API);
  }

  static HttpResponse<String> send(
      int port, String method, String path, String jwt, String body, String contentType, String accept)
      throws Exception {
    var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .timeout(Duration.ofSeconds(10)).header("Accept", accept);
    if (jwt != null) {
      request.header("Authorization", "Bearer " + jwt);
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

  static JsonNode assertError(HttpResponse<String> response, ErrorCode code) {
    assertEquals(code.status(), response.statusCode());
    assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith(JsonApiMedia.JSON_API));
    var document = json(response);
    assertFalse(document.has("data"));
    var errors = document.path("errors");
    assertTrue(errors.isArray());
    var error = errors.path(0);
    UUID.fromString(error.path("id").stringValue());
    assertEquals(code.name(), error.path("code").stringValue());
    assertEquals(Integer.toString(code.status()), error.path("status").stringValue());
    assertEquals(code.title(), error.path("title").stringValue());
    return error;
  }
}
