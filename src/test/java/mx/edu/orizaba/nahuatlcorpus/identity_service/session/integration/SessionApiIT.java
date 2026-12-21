package mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration;

import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.LOGOUT;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.ME;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.PASSWORD;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.REFRESH;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.SESSIONS;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.access;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.assertError;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.body;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.login;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.refresh;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.refreshValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiMedia;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.Role;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountRepository;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountWriter;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserStatus;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.integration.RegistrationApiTestConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "identity.app.min-version-code=10")
@Import(RegistrationApiTestConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class SessionApiIT {
  @Autowired UserAccountWriter writer;
  @Autowired UserAccountRepository accounts;
  @Autowired PasswordEncoder passwords;
  @Autowired JdbcTemplate jdbc;
  @LocalServerPort int port;

  private String userEmail;
  private UUID userId;

  @DynamicPropertySource
  static void keys(DynamicPropertyRegistry registry) {
    SessionApi.keys(registry);
  }

  @BeforeEach
  void setup() {
    accounts.deleteAllInBatch();
    userEmail = SessionApi.accountEmail();
    userId = writer.create("Fixture contributor", userEmail, passwords.encode(PASSWORD)).id();
  }

  @Test
  void successfulAndFailedLoginLogsExcludeCredentials(CapturedOutput output) throws Exception {
    String successId = "abc12345-" + UUID.randomUUID();
    String failureId = "abc12345-" + UUID.randomUUID();
    String authenticatedId = "abc12345-" + UUID.randomUUID();
    String wrongPassword = "Synthetic incorrect password";
    int stdoutStart = output.getOut().length();
    int stderrStart = output.getErr().length();

    String accessToken;
    String refreshToken;
    try (var client = HttpClient.newHttpClient()) {
      var response = loginWithRequestId(client, PASSWORD, successId);
      assertEquals(201, response.statusCode());
      assertEquals(successId, response.headers().firstValue("X-Request-Id").orElseThrow());

      var rejected = loginWithRequestId(client, wrongPassword, failureId);
      assertError(rejected, ErrorCode.INVALID_CREDENTIALS);
      assertEquals(failureId, rejected.headers().firstValue("X-Request-Id").orElseThrow());
      accessToken = access(response);
      refreshToken = refreshValue(response);
      var authenticatedRequest = HttpRequest.newBuilder(URI.create("http://localhost:" + port + ME))
          .timeout(Duration.ofSeconds(10))
          .header("Accept", JsonApiMedia.JSON_API)
          .header("Authorization", "Bearer " + accessToken)
          .header("X-Request-Id", authenticatedId)
          .GET()
          .build();
      var authenticated = client.send(authenticatedRequest, HttpResponse.BodyHandlers.discarding());
      assertEquals(200, authenticated.statusCode());
      assertEquals(authenticatedId, authenticated.headers().firstValue("X-Request-Id").orElseThrow());
    }

    var expected = Map.of(successId, 201, failureId, 401, authenticatedId, 200);
    var mapper = JsonMapper.builder().build();
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
    for (var request : expected.entrySet()) {
      String id = request.getKey();
      String message = "HTTP request completed with status " + request.getValue();
      boolean found;
      do {
        found = output.getOut().substring(stdoutStart).lines()
            .filter(line -> line.startsWith("{") && line.contains(id) && line.contains(message))
            .map(mapper::readTree)
            .anyMatch(event -> id.equals(event.path("request").path("id").stringValue())
                && message.equals(event.path("message").stringValue())
                && "identity-service".equals(event.path("service").path("name").stringValue()));
        if (!found) {
          Thread.sleep(10);
        }
      } while (!found && System.nanoTime() < deadline);
      assertTrue(found, "Expected a correlated JSON completion record for " + request.getValue());
    }

    String logs = (output.getOut().substring(stdoutStart) + output.getErr().substring(stderrStart))
        .toLowerCase(Locale.ROOT);
    for (String value : List.of(PASSWORD, wrongPassword, accessToken, refreshToken,
        "Bearer " + accessToken, "Authorization", userEmail, "Fixture contributor")) {
      assertFalse(logs.contains(value.toLowerCase(Locale.ROOT)), "Captured login logs exposed fixture data");
    }
  }

  private HttpResponse<String> loginWithRequestId(HttpClient client, String password, String requestId)
      throws Exception {
    var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + SESSIONS))
        .timeout(Duration.ofSeconds(10))
        .header("Accept", JsonApiMedia.JSON_API)
        .header("Content-Type", JsonApiMedia.JSON_API)
        .header("X-Request-Id", requestId)
        .POST(HttpRequest.BodyPublishers.ofString(login(userEmail, password)))
        .build();
    return client.send(request, HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void loginRequiresAnUpdateOnlyForOlderApps() throws Exception {
    var credentials = login(userEmail, PASSWORD);
    assertUpdateRequired(postWithVersion(SESSIONS, credentials, "9"));
    for (String version : List.of("10", "11")) {
      var response = postWithVersion(SESSIONS, credentials, version);
      assertEquals(201, response.statusCode());
      assertFalse(access(response).isBlank());
    }
    assertEquals(201, send("POST", SESSIONS, null, credentials).statusCode());
  }

  @Test
  void rejectedRefreshLeavesTheTokenUsableAfterUpdate() throws Exception {
    var session = send("POST", SESSIONS, null, login(userEmail, PASSWORD));
    var request = refresh(refreshValue(session));
    assertUpdateRequired(postWithVersion(REFRESH, request, "9"));
    assertEquals(200, postWithVersion(REFRESH, request, "10").statusCode());
  }

  private static void assertUpdateRequired(HttpResponse<String> response) {
    assertError(response, ErrorCode.APP_UPDATE_REQUIRED);
    assertEquals(426, response.statusCode());
    assertEquals(10, body(response).at("/errors/0/meta/minVersionCode").intValue());
    assertTrue(response.headers().allValues("Set-Cookie").isEmpty());
    assertFalse(response.body().contains("accessToken"));
    assertFalse(response.body().contains("refreshToken"));
  }

  private HttpResponse<String> postWithVersion(String path, String document, String version)
      throws Exception {
    var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .timeout(Duration.ofSeconds(10))
        .header("Accept", JsonApiMedia.JSON_API)
        .header("Content-Type", JsonApiMedia.JSON_API)
        .header("X-App-Version", version)
        .POST(HttpRequest.BodyPublishers.ofString(document))
        .build();
    try (var client = HttpClient.newHttpClient()) {
      return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
  }

  @Test
  void loginAuthenticatesAndJwksVerifiesToken() throws Exception {
    var response = send("POST", SESSIONS, null, login(userEmail.toUpperCase(java.util.Locale.ROOT), PASSWORD));
    assertEquals(201, response.statusCode());
    assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
    var document = body(response);
    assertEquals("sessions", document.at("/data/type").stringValue());
    assertEquals("users", document.at("/data/relationships/user/data/type").stringValue());
    assertEquals(userId.toString(), document.at("/data/relationships/user/data/id").stringValue());
    assertEquals(userId.toString(), document.at("/included/0/id").stringValue());
    assertTrue(Instant.parse(document.at("/data/attributes/refreshTokenExpiresAt").stringValue())
        .isAfter(Instant.now().plusSeconds(29 * 24 * 60 * 60)));
    assertFalse(response.body().contains(PASSWORD));
    assertEquals(userId.toString(),
        body(send("GET", ME, access(response), null)).at("/data/id").stringValue());

    var jwksResponse = send("GET", "/oauth2/jwks", null, null);
    assertEquals(200, jwksResponse.statusCode());
    var keys = JWKSet.parse(jwksResponse.body());
    assertEquals(2, keys.getKeys().size());
    assertTrue(keys.getKeys().stream().noneMatch(key -> key.isPrivate()));
    var token = SignedJWT.parse(access(response));
    var signingKey = (ECKey) keys.getKeyByKeyId(token.getHeader().getKeyID());
    assertTrue(token.verify(new ECDSAVerifier(signingKey)));
    assertEquals(signingKey.computeThumbprint().toString(), signingKey.getKeyID());
  }

  @Test
  void rotateThenReplayRevokesReplacementButNotOtherFamilies() throws Exception {
    var first = send("POST", SESSIONS, null, login(userEmail, PASSWORD));
    var other = send("POST", SESSIONS, null, login(userEmail, PASSWORD));
    assertEquals(201, first.statusCode());
    assertEquals(201, other.statusCode());
    var second = send("POST", REFRESH, null, refresh(refreshValue(first)));
    assertEquals(200, second.statusCode());
    assertEquals(body(first).at("/data/id"), body(second).at("/data/id"));
    assertFalse(refreshValue(first).equals(refreshValue(second)));
    assertEquals(1, jdbc.queryForObject("""
        SELECT count(*) FROM identity_service.refresh_tokens
        WHERE user_id = ? AND revoked_at IS NOT NULL AND rotated_at IS NOT NULL AND replaced_by IS NOT NULL
        """, Integer.class, userId));

    assertError(send("POST", REFRESH, null, refresh(refreshValue(first))), ErrorCode.INVALID_REFRESH_TOKEN);
    assertError(send("POST", REFRESH, null, refresh(refreshValue(second))), ErrorCode.INVALID_REFRESH_TOKEN);
    assertEquals(200, send("POST", REFRESH, null, refresh(refreshValue(other))).statusCode());
  }

  @Test
  void concurrentRefreshesIssueOneReplacementAndRevokeItOnReplay() throws Exception {
    var original = send("POST", SESSIONS, null, login(userEmail, PASSWORD));
    assertEquals(201, original.statusCode());
    String request = refresh(refreshValue(original));
    try (var executor = Executors.newFixedThreadPool(2)) {
      var first = executor.submit(() -> send("POST", REFRESH, null, request));
      var second = executor.submit(() -> send("POST", REFRESH, null, request));
      var firstResponse = first.get(20, TimeUnit.SECONDS);
      var secondResponse = second.get(20, TimeUnit.SECONDS);
      assertEquals(List.of(200, 401),
          List.of(firstResponse.statusCode(), secondResponse.statusCode()).stream().sorted().toList());
      var issued = firstResponse.statusCode() == 200 ? firstResponse : secondResponse;
      assertError(send("POST", REFRESH, null, refresh(refreshValue(issued))), ErrorCode.INVALID_REFRESH_TOKEN);
    }
  }

  @Test
  void logoutRequiresBearerAndIsIdempotent() throws Exception {
    var session = send("POST", SESSIONS, null, login(userEmail, PASSWORD));
    String refresh = refresh(refreshValue(session));
    assertError(send("DELETE", LOGOUT, null, refresh), ErrorCode.AUTHENTICATION_REQUIRED);
    for (int i = 0; i < 2; i++) {
      var result = send("DELETE", LOGOUT, access(session), refresh);
      assertEquals(204, result.statusCode());
      assertTrue(result.body().isEmpty());
    }
    assertError(send("POST", REFRESH, null, refresh), ErrorCode.INVALID_REFRESH_TOKEN);
  }

  @Test
  void roleAndStatusChangesRevokeAccessAndAllRefreshFamilies() throws Exception {
    String adminEmail = SessionApi.accountEmail();
    writer.create("Fixture administrator", adminEmail, passwords.encode(PASSWORD),
        Set.of(Role.ADMIN), UserStatus.ACTIVE);
    var admin = send("POST", SESSIONS, null, login(adminEmail, PASSWORD));
    var first = send("POST", SESSIONS, null, login(userEmail, PASSWORD));
    var other = send("POST", SESSIONS, null, login(userEmail, PASSWORD));

    assertEquals(200, change(access(admin), 0, "\"roles\":[\"SPECIALIST\"]").statusCode());
    assertEquals(2, jdbc.queryForObject("""
        SELECT count(*) FROM identity_service.refresh_tokens WHERE user_id = ? AND revoked_at IS NOT NULL
        """, Integer.class, userId));
    assertError(send("GET", ME, access(first), null), ErrorCode.AUTHENTICATION_REQUIRED);
    assertError(send("POST", REFRESH, null, refresh(refreshValue(first))), ErrorCode.INVALID_REFRESH_TOKEN);
    assertError(send("POST", REFRESH, null, refresh(refreshValue(other))), ErrorCode.INVALID_REFRESH_TOKEN);

    var fresh = send("POST", SESSIONS, null, login(userEmail, PASSWORD));
    assertEquals(201, fresh.statusCode());
    assertEquals("SPECIALIST", body(fresh).at("/included/0/attributes/roles/0").stringValue());
    assertEquals(200, change(access(admin), 1, "\"status\":\"DISABLED\"").statusCode());
    assertError(send("POST", SESSIONS, null, login(userEmail, PASSWORD)), ErrorCode.ACCOUNT_DISABLED);
    assertError(send("POST", SESSIONS, null, login(userEmail, "wrong password")), ErrorCode.INVALID_CREDENTIALS);
    assertError(send("POST", REFRESH, null, refresh(refreshValue(fresh))), ErrorCode.INVALID_REFRESH_TOKEN);
  }

  @Test
  void loginFailuresShareResponseAndEventuallyReturnRetryAfter() throws Exception {
    // A rejected app must leave all ten failed attempts available.
    assertUpdateRequired(postWithVersion(SESSIONS, login(userEmail, "wrong password"), "9"));
    String unknown = SessionApi.accountEmail();
    for (String email : List.of(userEmail, unknown)) {
      for (int i = 0; i < 10; i++) {
        assertError(send("POST", SESSIONS, null, login(email, "wrong password")), ErrorCode.INVALID_CREDENTIALS);
      }
      var limited = send("POST", SESSIONS, null, login(email, "wrong password"));
      assertError(limited, ErrorCode.TOO_MANY_LOGIN_ATTEMPTS);
      long delay = Long.parseLong(limited.headers().firstValue("Retry-After").orElseThrow());
      assertTrue(delay >= 1 && delay <= 900);
    }
  }

  @Test
  void validatesDocumentsAndMediaBeforeAuthentication() throws Exception {
    assertError(send("POST", SESSIONS, null, "{"), ErrorCode.MALFORMED_JSON);
    assertError(send("POST", SESSIONS, null, "{\"data\":{\"type\":\"sessions\",\"attributes\":{}}}"),
        ErrorCode.REQUIRED_FIELD);
    assertError(send("POST", REFRESH, null, refresh("invalid")), ErrorCode.INVALID_REFRESH_TOKEN);
    assertError(SessionApi.send(port, "POST", SESSIONS, null, "{", "application/json", JsonApiMedia.JSON_API),
        ErrorCode.UNSUPPORTED_MEDIA_TYPE);
    assertError(SessionApi.send(port, "POST", SESSIONS, null, "{", JsonApiMedia.JSON_API, "application/json"),
        ErrorCode.NOT_ACCEPTABLE);
  }

  private HttpResponse<String> change(String admin, int version, String attributes) throws Exception {
    String request = """
        {"data":{"type":"users","id":"%s","meta":{"version":%d},"attributes":{%s}}}
        """.formatted(userId, version, attributes);
    return send("PATCH", "/api/v1/users/" + userId, admin, request);
  }

  private HttpResponse<String> send(String method, String path, String access, String request)
      throws Exception {
    return SessionApi.send(port, method, path, access, request);
  }
}
