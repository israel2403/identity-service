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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.time.Instant;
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
class ReleaseCodesApiIT {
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
  void aQrCodeFromTheFirstPhoneLetsTheSecondInAndSignsTheFirstOut() throws Exception {
    var onFirst = login(first.login(email, PASSWORD));
    assertEquals(201, onFirst.statusCode());
    assertError(login(second.login(email, PASSWORD)), ErrorCode.DEVICE_IN_USE);

    var onSecond = login(withCode(second.login(email, PASSWORD),
        first.releaseQr(userId, secret(onFirst), Instant.now(), 4)));
    assertEquals(201, onSecond.statusCode());
    assertError(send(REFRESH, Map.of("refreshToken", refreshValue(onFirst))), ErrorCode.INVALID_REFRESH_TOKEN);
    var freed = jdbc.queryForMap("""
        SELECT release_reason, pending_uploads, release_secret FROM identity_service.devices WHERE device_uid = ?
        """, first.id);
    assertEquals("RELEASE_CODE", freed.get("release_reason"));
    assertEquals(4, freed.get("pending_uploads"));
    assertNull(freed.get("release_secret"));
  }

  @Test
  void theTypedCodeWorksTooHoweverItIsTyped() throws Exception {
    var onFirst = login(first.login(email, PASSWORD));
    String code = first.releaseShortCode(secret(onFirst), Instant.now());
    String typed = code.substring(0, 4).toLowerCase() + "-" + code.substring(4);
    assertEquals(201, login(withCode(second.login(email, PASSWORD), typed)).statusCode());
  }

  @Test
  void aCodeOnlyWorksUntilThePhoneThatMadeItSignsInAgain() throws Exception {
    var onFirst = login(first.login(email, PASSWORD));
    String shortCode = first.releaseShortCode(secret(onFirst), Instant.now());
    String qr = first.releaseQr(userId, secret(onFirst), Instant.now(), 0);
    var again = login(first.login(email, PASSWORD));
    assertEquals(201, again.statusCode());
    assertFalse(secret(onFirst).equals(secret(again)));

    assertReleaseCodeRefused(login(withCode(second.login(email, PASSWORD), shortCode)));
    assertReleaseCodeRefused(login(withCode(second.login(email, PASSWORD), qr)));

    // Used once, the code can't free the phone after it signs in again.
    String fresh = first.releaseQr(userId, secret(again), Instant.now(), 0);
    var onSecond = login(withCode(second.login(email, PASSWORD), fresh));
    assertEquals(201, onSecond.statusCode());
    SessionApi.send(port, "DELETE", LOGOUT, SessionApi.access(onSecond),
        SessionApi.refresh(refreshValue(onSecond)));
    assertEquals(201, login(first.login(email, PASSWORD)).statusCode());
    assertReleaseCodeRefused(login(withCode(second.login(email, PASSWORD), fresh)));
  }

  @Test
  void aCodeMadeByAnotherPhoneIsRefused() throws Exception {
    var onFirst = login(first.login(email, PASSWORD));
    var third = new TestPhone("Moto G (Ana)");
    // Even knowing the secret, a phone without the first phone's key can't make its QR code.
    String forged = third.releaseQr(userId, secret(onFirst), Instant.now(), 0).replace(third.id.toString(),
        first.id.toString());
    assertReleaseCodeRefused(login(withCode(second.login(email, PASSWORD), forged)));
  }

  @Test
  void wrongCodesCountAsFailedSignInsAndEventuallyWait() throws Exception {
    login(first.login(email, PASSWORD));
    for (int i = 0; i < 10; i++) {
      assertReleaseCodeRefused(login(withCode(second.login(email, PASSWORD), "AAAA-AAAA")));
    }
    var limited = login(withCode(second.login(email, PASSWORD), "AAAA-AAAA"));
    assertError(limited, ErrorCode.TOO_MANY_LOGIN_ATTEMPTS);
  }

  @Test
  void aValidCodeWithAWrongPasswordFreesNothing() throws Exception {
    var onFirst = login(first.login(email, PASSWORD));
    String code = first.releaseShortCode(secret(onFirst), Instant.now());
    assertError(login(withCode(second.login(email, "Synthetic incorrect password"), code)),
        ErrorCode.INVALID_CREDENTIALS);
    assertEquals(200, send(REFRESH, Map.of("refreshToken", refreshValue(onFirst))).statusCode());
  }

  @Test
  void onlyAPhoneGetsASecretAndOnlyAPhoneMayUseACode() throws Exception {
    var legacy = SessionApi.send(port, "POST", SESSIONS, null, SessionApi.login(email, PASSWORD));
    assertTrue(body(legacy).at("/data/attributes/deviceReleaseSecret").isMissingNode());
    var onFirst = login(first.login(email, PASSWORD));
    var refreshed = send(REFRESH, Map.of("refreshToken", refreshValue(onFirst)));
    assertTrue(body(refreshed).at("/data/attributes/deviceReleaseSecret").isMissingNode());

    var noPhone = new HashMap<String, Object>(Map.of("email", email, "password", PASSWORD, "releaseCode", "AAAAAAAA"));
    assertError(login(noPhone), ErrorCode.REQUIRED_FIELD);
  }

  private static Map<String, Object> withCode(Map<String, Object> attributes, String code) {
    attributes.put("releaseCode", code);
    return attributes;
  }

  private static String secret(HttpResponse<String> response) {
    return body(response).at("/data/attributes/deviceReleaseSecret").stringValue();
  }

  private static void assertReleaseCodeRefused(HttpResponse<String> response) {
    assertError(response, ErrorCode.INVALID_VALUE);
    assertEquals("/data/attributes/releaseCode", body(response).at("/errors/0/source/pointer").stringValue());
  }

  private HttpResponse<String> login(Map<String, Object> attributes) throws Exception {
    return send(SESSIONS, attributes);
  }

  private HttpResponse<String> send(String path, Map<String, ?> attributes) throws Exception {
    return SessionApi.send(port, "POST", path, null, SessionApi.document("sessions", attributes));
  }
}
