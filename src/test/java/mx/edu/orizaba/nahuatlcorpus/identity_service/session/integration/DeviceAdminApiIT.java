package mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration;

import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.LOGOUT;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.PASSWORD;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.REFRESH;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.SESSIONS;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.access;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.assertError;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.body;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.refreshValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.Role;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountRepository;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountWriter;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserStatus;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.events.JdbcUserOutbox;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.integration.RegistrationApiTestConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(RegistrationApiTestConfiguration.class)
class DeviceAdminApiIT {
  @Autowired UserAccountWriter writer;
  @Autowired UserAccountRepository accounts;
  @Autowired PasswordEncoder passwords;
  @Autowired JdbcTemplate jdbc;
  @Autowired JdbcUserOutbox outbox;
  @LocalServerPort int port;

  private String email;
  private UUID userId;
  private UUID adminId;
  private String adminToken;
  private final TestPhone lost = new TestPhone("Moto G (Ana)");
  private final TestPhone replacement = new TestPhone("Samsung A15");

  @DynamicPropertySource
  static void keys(DynamicPropertyRegistry registry) {
    SessionApi.keys(registry);
  }

  @BeforeEach
  void setup() throws Exception {
    accounts.deleteAllInBatch();
    email = SessionApi.accountEmail();
    userId = writer.create("Fixture contributor", email, passwords.encode(PASSWORD)).id();
    String adminEmail = SessionApi.accountEmail();
    adminId = writer.create("Fixture administrator", adminEmail, passwords.encode(PASSWORD),
        Set.of(Role.ADMIN), UserStatus.ACTIVE).id();
    adminToken = access(SessionApi.send(port, "POST", SESSIONS, null, SessionApi.login(adminEmail, PASSWORD)));
  }

  @Test
  void anAdminFreesALostPhoneSoTheAccountCanSignInOnAnother() throws Exception {
    var onLost = login(lost.login(email, PASSWORD));
    assertError(login(replacement.login(email, PASSWORD)), ErrorCode.DEVICE_IN_USE);

    var listed = get(devicesOf(userId), adminToken);
    assertEquals(200, listed.statusCode());
    var device = body(listed).at("/data/0");
    assertEquals("devices", device.path("type").stringValue());
    assertEquals("Moto G (Ana)", device.at("/attributes/name").stringValue());
    assertEquals("ACTIVE", device.at("/attributes/status").stringValue());
    assertFalse(listed.body().contains(lost.publicKey()));
    assertFalse(listed.body().contains(lost.id.toString()));
    String deviceId = device.path("id").stringValue();

    var released = release(deviceId, adminToken, "Teléfono perdido, avisó por llamada");
    assertEquals(200, released.statusCode());
    assertEquals("RELEASED", body(released).at("/data/attributes/status").stringValue());
    assertEquals("ADMIN", body(released).at("/data/attributes/releaseReason").stringValue());

    assertError(post(REFRESH, Map.of("refreshToken", refreshValue(onLost))), ErrorCode.INVALID_REFRESH_TOKEN);
    assertEquals(201, login(replacement.login(email, PASSWORD)).statusCode());

    var history = jdbc.queryForMap(
        "SELECT kind, released_by, note, user_id FROM identity_service.device_releases WHERE user_id = ?", userId);
    assertEquals("ADMIN", history.get("kind"));
    assertEquals(adminId, history.get("released_by"));
    assertEquals(userId, history.get("user_id"));
    assertEquals("Teléfono perdido, avisó por llamada", history.get("note"));

    // Only account events are relayed until notifications are turned on; the notice waits for it.
    assertTrue(outbox.unpublished(1000).stream().noneMatch(event -> "notifications".equals(event.stream())));
    var notices = noticesFor(userId);
    assertEquals(1, notices.size());
    var notice = notices.getFirst();
    assertEquals("NotificationRequested", notice.type());
    assertEquals(userId, notice.userId());
    assertEquals(userId.toString(), notice.data().path("userId").stringValue());
    assertEquals("A1", notice.data().path("rule").stringValue());
    assertTrue(notice.data().path("body").stringValue().contains("Moto G (Ana)"));
    assertFalse(notice.data().toString().contains("perdido"), "the admin's note stays in the audit only");

    assertError(release(deviceId, adminToken, "Otra vez"), ErrorCode.INVALID_STATE_TRANSITION);
  }

  @Test
  void onlyAnAdminMayFreeAPhoneAndPeopleSeeOnlyTheirOwnPhones() throws Exception {
    var onLost = login(lost.login(email, PASSWORD));
    String ownToken = access(onLost);
    var own = get(devicesOf(userId), ownToken);
    assertEquals(200, own.statusCode());
    String deviceId = body(own).at("/data/0/id").stringValue();

    assertError(release(deviceId, ownToken, "Lo perdí"), ErrorCode.INSUFFICIENT_ROLE);
    assertError(release(deviceId, null, "Lo perdí"), ErrorCode.AUTHENTICATION_REQUIRED);
    assertError(get(devicesOf(adminId), ownToken), ErrorCode.RESOURCE_NOT_FOUND);
    assertError(get(devicesOf(userId), null), ErrorCode.AUTHENTICATION_REQUIRED);
    assertError(get(devicesOf(UUID.randomUUID()), adminToken), ErrorCode.RESOURCE_NOT_FOUND);
    assertError(release(UUID.randomUUID().toString(), adminToken, "Teléfono perdido"), ErrorCode.RESOURCE_NOT_FOUND);
    assertEquals(200, post(REFRESH, Map.of("refreshToken", refreshValue(onLost))).statusCode());
  }

  @Test
  void aReleaseNeedsAReasonAndOnlyChangesTheStatus() throws Exception {
    login(lost.login(email, PASSWORD));
    String deviceId = body(get(devicesOf(userId), adminToken)).at("/data/0/id").stringValue();
    String path = "/api/v1/devices/" + deviceId;

    assertPointer(patch(path, Map.of("status", "RELEASED")), ErrorCode.REQUIRED_FIELD, "/data/attributes");
    assertPointer(release(deviceId, adminToken, "ok"), ErrorCode.INVALID_VALUE, "/data/attributes/releaseNote");
    assertPointer(release(deviceId, adminToken, "x".repeat(501)), ErrorCode.INVALID_VALUE,
        "/data/attributes/releaseNote");
    assertPointer(patch(path, Map.of("status", "ACTIVE", "releaseNote", "Teléfono perdido")),
        ErrorCode.INVALID_VALUE, "/data/attributes/status");
    assertPointer(patch(path, Map.of("status", "RELEASED", "releaseNote", "Teléfono perdido", "name", "x")),
        ErrorCode.UNSUPPORTED_FIELD, "/data/attributes");
    var wrongId = SessionApi.send(port, "PATCH", path, adminToken, SessionApi.json(
        Map.of("data", Map.of("type", "devices", "id", UUID.randomUUID().toString(),
            "attributes", Map.of("status", "RELEASED", "releaseNote", "Teléfono perdido")))));
    assertError(wrongId, ErrorCode.RESOURCE_TYPE_CONFLICT);
    assertEquals(0, jdbc.queryForObject(
        "SELECT count(*) FROM identity_service.device_releases WHERE user_id = ?", Integer.class, userId));
  }

  @Test
  void signingOutAndReleaseCodesAreRecordedToo() throws Exception {
    var onLost = login(lost.login(email, PASSWORD));
    var out = SessionApi.send(port, "DELETE", LOGOUT, access(onLost), SessionApi.refresh(refreshValue(onLost)));
    assertEquals(204, out.statusCode());
    var onReplacement = login(replacement.login(email, PASSWORD));
    var withCode = lost.login(email, PASSWORD);
    withCode.put("releaseCode", replacement.releaseShortCode(
        body(onReplacement).at("/data/attributes/deviceReleaseSecret").stringValue(), Instant.now()));
    assertEquals(201, login(withCode).statusCode());

    var kinds = jdbc.queryForList("""
        SELECT kind FROM identity_service.device_releases WHERE released_by = ? ORDER BY created_at
        """, String.class, userId);
    assertEquals(List.of("SIGNED_OUT", "RELEASE_CODE"), kinds);
    assertTrue(noticesFor(userId).isEmpty());
  }

  private List<JdbcUserOutbox.PendingEvent> noticesFor(UUID user) {
    return outbox.unpublished(1000, Set.of(JdbcUserOutbox.NOTIFICATIONS)).stream()
        .filter(event -> event.userId().equals(user)).toList();
  }

  private static String devicesOf(UUID user) {
    return "/api/v1/users/" + user + "/devices";
  }

  private HttpResponse<String> release(String deviceId, String token, String note) throws Exception {
    return SessionApi.send(port, "PATCH", "/api/v1/devices/" + deviceId, token, SessionApi.json(
        Map.of("data", Map.of("type", "devices", "id", deviceId,
            "attributes", Map.of("status", "RELEASED", "releaseNote", note)))));
  }

  private HttpResponse<String> patch(String path, Map<String, Object> attributes) throws Exception {
    String id = path.substring(path.lastIndexOf('/') + 1);
    return SessionApi.send(port, "PATCH", path, adminToken, SessionApi.json(
        Map.of("data", Map.of("type", "devices", "id", id, "attributes", attributes))));
  }

  private HttpResponse<String> get(String path, String token) throws Exception {
    return SessionApi.send(port, "GET", path, token, null);
  }

  private HttpResponse<String> login(Map<String, Object> attributes) throws Exception {
    return post(SESSIONS, attributes);
  }

  private HttpResponse<String> post(String path, Map<String, ?> attributes) throws Exception {
    return SessionApi.send(port, "POST", path, null, SessionApi.document("sessions", attributes));
  }

  private static void assertPointer(HttpResponse<String> response, ErrorCode code, String pointer) {
    assertError(response, code);
    assertEquals(pointer, body(response).at("/errors/0/source/pointer").stringValue());
  }
}
