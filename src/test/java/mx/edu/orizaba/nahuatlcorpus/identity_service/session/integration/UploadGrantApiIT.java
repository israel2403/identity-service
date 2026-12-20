package mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration;

import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.PASSWORD;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.SESSIONS;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.access;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.assertError;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.body;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nimbusds.jwt.SignedJWT;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.Role;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountRepository;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountWriter;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserStatus;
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

/** A freed phone keeps sending what it recorded before it was freed, and nothing else. */
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(RegistrationApiTestConfiguration.class)
class UploadGrantApiIT {
  private static final String GRANTS = "/api/v1/upload-grants";

  @Autowired UserAccountWriter writer;
  @Autowired UserAccountRepository accounts;
  @Autowired PasswordEncoder passwords;
  @Autowired JdbcTemplate jdbc;
  @LocalServerPort int port;

  private String email;
  private UUID userId;
  private String adminToken;
  private final TestPhone old = new TestPhone("Moto G (Ana)");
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
    writer.create("Fixture administrator", adminEmail, passwords.encode(PASSWORD), Set.of(Role.ADMIN),
        UserStatus.ACTIVE);
    adminToken = access(SessionApi.send(port, "POST", SESSIONS, null, SessionApi.login(adminEmail, PASSWORD)));
  }

  @Test
  void aPhoneFreedByAnAdminGetsAnUploadOnlyTokenFor90Days() throws Exception {
    login(old);
    String deviceId = release(adminRelease(true));
    var releasedAt = instant("released_at", deviceId);
    assertEquals(Duration.ofDays(90), Duration.between(releasedAt, instant("uploads_until", deviceId)));

    var granted = grant(old, userId, Instant.now());
    assertEquals(201, granted.statusCode());
    assertEquals("no-store", granted.headers().firstValue("Cache-Control").orElse(""));
    var attributes = body(granted).at("/data/attributes");
    assertEquals(releasedAt.toString(), attributes.path("recordedBefore").stringValue());
    var claims = SignedJWT.parse(attributes.path("accessToken").stringValue()).getJWTClaimsSet();
    assertEquals(List.of("nahuatl-corpus-uploads"), claims.getAudience());
    assertEquals(userId.toString(), claims.getSubject());
    assertEquals(old.id.toString(), claims.getStringClaim("device"));
    assertEquals("Fixture contributor", claims.getStringClaim("name"));
    assertEquals(releasedAt.getEpochSecond(), claims.getLongClaim("recorded_before"));
    assertNull(claims.getClaim("roles"), "an upload token carries no role");
    assertTrue(claims.getExpirationTime().toInstant().isBefore(Instant.now().plus(Duration.ofMinutes(16))));

    // No other API of identity takes it, not even the person's own phone list.
    var own = SessionApi.send(port, "GET", "/api/v1/users/" + userId + "/devices",
        attributes.path("accessToken").stringValue(), null);
    assertError(own, ErrorCode.AUTHENTICATION_REQUIRED);

    var listed = body(SessionApi.send(port, "GET", "/api/v1/users/" + userId + "/devices", adminToken, null));
    assertEquals(attributes.path("uploadsUntil").stringValue(), listed.at("/data/0/attributes/uploadsUntil").stringValue());
  }

  @Test
  void aStolenPhoneSendsNothingAndAnEndedPeriodIsSaidPlainly() throws Exception {
    login(old);
    release(adminRelease(false));
    assertError(grant(old, userId, Instant.now()), ErrorCode.UPLOAD_PERIOD_ENDED);

    var other = new TestPhone("Nokia");
    login(other);
    jdbc.update("""
        UPDATE identity_service.refresh_tokens SET revoked_at = now()
        WHERE device_id = (SELECT id FROM identity_service.devices WHERE device_uid = ?)
        """, other.id);
    jdbc.update("""
        UPDATE identity_service.devices SET released_at = now() - interval '91 days',
          uploads_until = now() - interval '1 day', release_reason = 'SIGNED_OUT' WHERE device_uid = ?
        """, other.id);
    assertError(grant(other, userId, Instant.now()), ErrorCode.UPLOAD_PERIOD_ENDED);
  }

  @Test
  void aPhoneStillHoldingTheAccountSignsInInstead() throws Exception {
    login(old);
    assertError(grant(old, userId, Instant.now()), ErrorCode.INVALID_STATE_TRANSITION);
  }

  @Test
  void aSilentPhoneIsFreedWhenAnotherSignsInAndKeepsItsUploads() throws Exception {
    login(old);
    // 30 days without signal: its sign-in expired, so it no longer holds the account.
    jdbc.update("""
        UPDATE identity_service.refresh_tokens SET issued_at = now() - interval '31 days',
          expires_at = now() - interval '1 day'
        WHERE device_id = (SELECT id FROM identity_service.devices WHERE device_uid = ?)
        """, old.id);
    login(replacement);

    var row = jdbc.queryForMap("""
        SELECT release_reason, released_at, uploads_until FROM identity_service.devices WHERE device_uid = ?
        """, old.id);
    assertEquals("REPLACED", row.get("release_reason"));
    assertEquals(1, jdbc.queryForObject(
        "SELECT count(*) FROM identity_service.device_releases WHERE user_id = ? AND kind = 'REPLACED'",
        Integer.class, userId));
    assertEquals(201, grant(old, userId, Instant.now()).statusCode());
    assertNull(jdbc.queryForObject(
        "SELECT released_at FROM identity_service.devices WHERE device_uid = ?", OffsetDateTime.class,
        replacement.id));
  }

  @Test
  void anythingThatIsNotThePhoneItselfGetsTheSame401() throws Exception {
    login(old);
    release(adminRelease(true));
    var stranger = new TestPhone("Desconocido");
    var impostor = Map.<String, Object>of("userId", userId.toString(), "deviceId", old.id.toString(),
        "signedAt", Instant.now().toString(), "proof", stranger.sign(message(userId, old.id, Instant.now())));

    assertError(post(impostor), ErrorCode.INVALID_CREDENTIALS);
    assertError(grant(stranger, userId, Instant.now()), ErrorCode.INVALID_CREDENTIALS);
    assertError(grant(old, UUID.randomUUID(), Instant.now()), ErrorCode.INVALID_CREDENTIALS);
    assertError(grant(old, userId, Instant.now().minus(Duration.ofMinutes(11))), ErrorCode.INVALID_CREDENTIALS);
    var signedForOther = grantAttributes(old, userId, Instant.now());
    signedForOther.put("signedAt", Instant.now().minusSeconds(5).toString());
    assertError(post(signedForOther), ErrorCode.INVALID_CREDENTIALS);

    jdbc.update("UPDATE identity_service.user_accounts SET status = 'DISABLED' WHERE id = ?", userId);
    assertError(grant(old, userId, Instant.now()), ErrorCode.INVALID_CREDENTIALS);
  }

  @Test
  void repeatedFailuresForOnePhoneAreSlowedDown() throws Exception {
    login(old);
    release(adminRelease(true));
    var stranger = new TestPhone("Desconocido");
    for (int attempt = 0; attempt < 10; attempt++) {
      var forged = grantAttributes(old, userId, Instant.now());
      forged.put("proof", stranger.sign(message(userId, old.id, Instant.now())));
      assertError(post(forged), ErrorCode.INVALID_CREDENTIALS);
    }
    var limited = grant(old, userId, Instant.now());
    assertError(limited, ErrorCode.TOO_MANY_LOGIN_ATTEMPTS);
    assertTrue(limited.headers().firstValue("Retry-After").isPresent());
  }

  @Test
  void malformedRequestsPointAtTheField() throws Exception {
    var attributes = grantAttributes(old, userId, Instant.now());
    attributes.remove("proof");
    assertPointer(post(attributes), ErrorCode.REQUIRED_FIELD, "/data/attributes");
    attributes = grantAttributes(old, userId, Instant.now());
    attributes.put("deviceId", "not-a-uuid");
    assertPointer(post(attributes), ErrorCode.INVALID_VALUE, "/data/attributes/deviceId");
    attributes = grantAttributes(old, userId, Instant.now());
    attributes.put("signedAt", "yesterday");
    assertPointer(post(attributes), ErrorCode.INVALID_VALUE, "/data/attributes/signedAt");
    attributes = grantAttributes(old, userId, Instant.now());
    attributes.put("roles", "ADMIN");
    assertPointer(post(attributes), ErrorCode.UNSUPPORTED_FIELD, "/data/attributes");
    attributes = grantAttributes(old, userId, Instant.now());
    attributes.put("proof", 7);
    assertPointer(post(attributes), ErrorCode.INVALID_TYPE, "/data/attributes/proof");
  }

  private Instant instant(String column, String deviceId) {
    return jdbc.queryForObject("SELECT " + column + " FROM identity_service.devices WHERE id = ?::uuid",
        OffsetDateTime.class, deviceId).toInstant();
  }

  private void login(TestPhone phone) throws Exception {
    var response = SessionApi.send(port, "POST", SESSIONS, null,
        SessionApi.document("sessions", phone.login(email, PASSWORD)));
    assertEquals(201, response.statusCode());
  }

  private Map<String, Object> adminRelease(boolean keepUploads) {
    var attributes = new HashMap<String, Object>();
    attributes.put("status", "RELEASED");
    attributes.put("releaseNote", keepUploads ? "Teléfono perdido" : "Teléfono robado");
    attributes.put("keepUploads", keepUploads);
    return attributes;
  }

  private String release(Map<String, Object> attributes) throws Exception {
    var listed = SessionApi.send(port, "GET", "/api/v1/users/" + userId + "/devices", adminToken, null);
    String deviceId = body(listed).at("/data/0/id").stringValue();
    var released = SessionApi.send(port, "PATCH", "/api/v1/devices/" + deviceId, adminToken, SessionApi.json(
        Map.of("data", Map.of("type", "devices", "id", deviceId, "attributes", attributes))));
    assertEquals(200, released.statusCode());
    assertFalse(released.body().contains("Teléfono"), "the note is not echoed back");
    return deviceId;
  }

  private static String message(UUID user, UUID device, Instant signedAt) {
    return String.join("\n", "tepetl-upload-grant", user.toString(), device.toString(), signedAt.toString());
  }

  private static Map<String, Object> grantAttributes(TestPhone phone, UUID user, Instant signedAt) {
    var attributes = new HashMap<String, Object>();
    attributes.put("userId", user.toString());
    attributes.put("deviceId", phone.id.toString());
    attributes.put("signedAt", signedAt.toString());
    attributes.put("proof", phone.sign(message(user, phone.id, signedAt)));
    return attributes;
  }

  private HttpResponse<String> grant(TestPhone phone, UUID user, Instant signedAt) throws Exception {
    return post(grantAttributes(phone, user, signedAt));
  }

  private HttpResponse<String> post(Map<String, ?> attributes) throws Exception {
    return SessionApi.send(port, "POST", GRANTS, null, SessionApi.document("upload-grants", attributes));
  }

  private static void assertPointer(HttpResponse<String> response, ErrorCode code, String pointer) {
    assertError(response, code);
    assertEquals(pointer, body(response).at("/errors/0/source/pointer").stringValue());
  }
}
