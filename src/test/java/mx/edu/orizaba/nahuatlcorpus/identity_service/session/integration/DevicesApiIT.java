package mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration;

import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.LOGOUT;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.PASSWORD;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.REFRESH;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.SESSIONS;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.assertError;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.body;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.refreshValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountRepository;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountWriter;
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
class DevicesApiIT {
  @Autowired UserAccountWriter writer;
  @Autowired UserAccountRepository accounts;
  @Autowired PasswordEncoder passwords;
  @Autowired JdbcTemplate jdbc;
  @LocalServerPort int port;

  private String email;
  private UUID userId;
  private final TestPhone first = new TestPhone("Moto G (Ana)");
  private final TestPhone second = new TestPhone("Samsung A15");

  @DynamicPropertySource
  static void keys(DynamicPropertyRegistry registry) {
    SessionApi.keys(registry);
  }

  @BeforeEach
  void setup() {
    accounts.deleteAllInBatch();
    email = SessionApi.accountEmail();
    userId = writer.create("Fixture contributor", email, passwords.encode(PASSWORD)).id();
  }

  @Test
  void aSecondPhoneIsRefusedWithTheFirstPhonesDetailsAndTheSamePhoneIsAlwaysAccepted() throws Exception {
    var signedIn = login(first.login(email, PASSWORD));
    assertEquals(201, signedIn.statusCode());
    var refreshed = send(REFRESH, Map.of("refreshToken", refreshValue(signedIn), "pendingUploads", 7));
    assertEquals(200, refreshed.statusCode());

    var refused = login(second.login(email, PASSWORD));
    assertError(refused, ErrorCode.DEVICE_IN_USE);
    var meta = body(refused).at("/errors/0/meta");
    assertEquals("Moto G (Ana)", meta.path("deviceName").stringValue());
    assertEquals(7, meta.path("pendingUploads").intValue());
    Instant lastSeen = Instant.parse(meta.path("lastSeenAt").stringValue());
    assertFalse(lastSeen.isBefore(Instant.now().minus(1, ChronoUnit.MINUTES)));

    assertEquals(201, login(first.login(email, PASSWORD)).statusCode());
    assertEquals(1, count("SELECT count(*) FROM identity_service.devices WHERE user_id = ?", userId));
  }

  @Test
  void aWrongPasswordFromAnotherPhoneRevealsNothingAboutTheFirstPhone() throws Exception {
    assertEquals(201, login(first.login(email, PASSWORD)).statusCode());
    var rejected = login(second.login(email, "Synthetic incorrect password"));
    assertError(rejected, ErrorCode.INVALID_CREDENTIALS);
    assertFalse(rejected.body().contains("Moto G"));
    assertFalse(body(rejected).at("/errors/0").has("meta"));
  }

  @Test
  void signingOutFreesThePhoneAndEndsEverySessionItHeld() throws Exception {
    var older = login(first.login(email, PASSWORD));
    var current = login(first.login(email, PASSWORD));
    var out = SessionApi.send(port, "DELETE", LOGOUT, SessionApi.access(current),
        SessionApi.document("sessions", Map.of("refreshToken", refreshValue(current))));
    assertEquals(204, out.statusCode());
    assertError(send(REFRESH, Map.of("refreshToken", refreshValue(older))), ErrorCode.INVALID_REFRESH_TOKEN);
    assertEquals("SIGNED_OUT", jdbc.queryForObject(
        "SELECT release_reason FROM identity_service.devices WHERE device_uid = ?", String.class, first.id));

    assertEquals(201, login(second.login(email, PASSWORD)).statusCode());
    // The first phone is now the other one, and its old release no longer matters to it.
    assertError(login(first.login(email, PASSWORD)), ErrorCode.DEVICE_IN_USE);
  }

  @Test
  void aPhoneSilentForThirtyDaysNoLongerHoldsTheAccount() throws Exception {
    assertEquals(201, login(first.login(email, PASSWORD)).statusCode());
    jdbc.update("UPDATE identity_service.refresh_tokens SET issued_at = now() - interval '31 days', expires_at = now() - interval '1 second'");
    assertEquals(201, login(second.login(email, PASSWORD)).statusCode());
  }

  @Test
  void loginsWithoutADeviceStillWorkWhileDevicesAreOptional() throws Exception {
    assertEquals(201, login(first.login(email, PASSWORD)).statusCode());
    var legacy = SessionApi.send(port, "POST", SESSIONS, null, SessionApi.login(email, PASSWORD));
    assertEquals(201, legacy.statusCode());
    assertEquals(200, send(REFRESH, Map.of("refreshToken", refreshValue(legacy))).statusCode());
    assertNull(jdbc.queryForObject("""
        SELECT device_id FROM identity_service.refresh_tokens WHERE family_id = ? LIMIT 1
        """, UUID.class, UUID.fromString(body(legacy).at("/data/id").stringValue())));
  }

  @Test
  void thePhoneMustProveItHoldsItsKey() throws Exception {
    var forged = first.login(email, PASSWORD);
    forged.put("deviceProof", second.sign("tepetl-device-login\n" + first.id + "\n" + email + "\n"
        + forged.get("deviceSignedAt")));
    assertPointer(login(forged), ErrorCode.INVALID_VALUE, "/data/attributes/deviceProof");

    var stale = first.login(email, PASSWORD, Instant.now().minus(11, ChronoUnit.MINUTES));
    assertPointer(login(stale), ErrorCode.INVALID_VALUE, "/data/attributes/deviceSignedAt");

    var otherCurve = TestPhone.generate("secp384r1");
    var wrongCurve = first.login(email, PASSWORD);
    wrongCurve.put("devicePublicKey", Base64.getEncoder().encodeToString(otherCurve.getPublic().getEncoded()));
    assertPointer(login(wrongCurve), ErrorCode.INVALID_VALUE, "/data/attributes/devicePublicKey");

    assertEquals(0, count("SELECT count(*) FROM identity_service.devices WHERE user_id = ?", userId));
  }

  @Test
  void aKnownPhoneIdCannotBeTakenOverWithAnotherKey() throws Exception {
    var signedIn = login(first.login(email, PASSWORD));
    SessionApi.send(port, "DELETE", LOGOUT, SessionApi.access(signedIn),
        SessionApi.document("sessions", Map.of("refreshToken", refreshValue(signedIn))));
    var impostor = new TestPhone("Moto G (Ana)");
    var attributes = impostor.login(email, PASSWORD);
    attributes.put("deviceId", first.id.toString());
    attributes.put("deviceProof", impostor.sign(String.join("\n", "tepetl-device-login", first.id.toString(), email,
        (String) attributes.get("deviceSignedAt"))));
    assertPointer(login(attributes), ErrorCode.INVALID_VALUE, "/data/attributes/devicePublicKey");
  }

  @Test
  void validatesDeviceFieldsAndThePendingCount() throws Exception {
    var partial = new HashMap<String, Object>(Map.of("email", email, "password", PASSWORD,
        "deviceId", first.id.toString()));
    assertPointer(login(partial), ErrorCode.REQUIRED_FIELD, "/data/attributes");

    var badId = first.login(email, PASSWORD);
    badId.put("deviceId", "phone-1");
    assertPointer(login(badId), ErrorCode.INVALID_VALUE, "/data/attributes/deviceId");

    var controlName = first.login(email, PASSWORD);
    controlName.put("deviceName", "Moto\u0007G");
    assertPointer(login(controlName), ErrorCode.INVALID_VALUE, "/data/attributes/deviceName");

    var longName = first.login(email, PASSWORD);
    longName.put("deviceName", "x".repeat(101));
    assertPointer(login(longName), ErrorCode.INVALID_VALUE, "/data/attributes/deviceName");

    var signedIn = login(first.login(email, PASSWORD));
    String token = refreshValue(signedIn);
    assertPointer(send(REFRESH, Map.of("refreshToken", token, "pendingUploads", "7")),
        ErrorCode.INVALID_TYPE, "/data/attributes/pendingUploads");
    assertPointer(send(REFRESH, Map.of("refreshToken", token, "pendingUploads", -1)),
        ErrorCode.INVALID_VALUE, "/data/attributes/pendingUploads");
    assertEquals(200, send(REFRESH, Map.of("refreshToken", token)).statusCode());
  }

  private HttpResponse<String> login(Map<String, Object> attributes) throws Exception {
    return send(SESSIONS, attributes);
  }

  private HttpResponse<String> send(String path, Map<String, ?> attributes) throws Exception {
    return SessionApi.send(port, "POST", path, null, SessionApi.document("sessions", attributes));
  }

  private int count(String sql, Object... arguments) {
    Integer value = jdbc.queryForObject(sql, Integer.class, arguments);
    return value == null ? 0 : value;
  }

  private static void assertPointer(HttpResponse<String> response, ErrorCode code, String pointer) {
    assertError(response, code);
    assertEquals(pointer, body(response).at("/errors/0/source/pointer").stringValue());
  }
}
