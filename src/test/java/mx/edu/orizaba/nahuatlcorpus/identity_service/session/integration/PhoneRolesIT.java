package mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration;

import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.PASSWORD;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.REFRESH;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.SESSIONS;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.assertError;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.refreshValue;
import static org.junit.jupiter.api.Assertions.assertEquals;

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

/** Contributors and specialists work only from phones; admin and service accounts don't. */
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "identity.devices.required-roles=CONTRIBUTOR,SPECIALIST")
@Import(RegistrationApiTestConfiguration.class)
class PhoneRolesIT {
  @Autowired UserAccountWriter writer;
  @Autowired UserAccountRepository accounts;
  @Autowired PasswordEncoder passwords;
  @Autowired JdbcTemplate jdbc;
  @LocalServerPort int port;

  @DynamicPropertySource
  static void keys(DynamicPropertyRegistry registry) {
    SessionApi.keys(registry);
  }

  @BeforeEach
  void clean() {
    accounts.deleteAllInBatch();
  }

  @Test
  void contributorsAndSpecialistsMustSignInWithAPhone() throws Exception {
    for (Role role : Set.of(Role.CONTRIBUTOR, Role.SPECIALIST)) {
      String email = account(role);

      var withoutPhone = SessionApi.send(port, "POST", SESSIONS, null, SessionApi.login(email, PASSWORD));
      assertError(withoutPhone, ErrorCode.REQUIRED_FIELD);

      var phone = new TestPhone("Moto G " + role);
      var withPhone = SessionApi.send(port, "POST", SESSIONS, null,
          SessionApi.document("sessions", phone.login(email, PASSWORD)));
      assertEquals(201, withPhone.statusCode(), role.name());
    }
  }

  @Test
  void adminsSignInWithoutAPhoneAndKeepRefreshing() throws Exception {
    String email = account(Role.ADMIN);

    var signedIn = SessionApi.send(port, "POST", SESSIONS, null, SessionApi.login(email, PASSWORD));
    assertEquals(201, signedIn.statusCode());
    assertEquals(200, SessionApi.send(port, "POST", REFRESH, null,
        SessionApi.refresh(refreshValue(signedIn))).statusCode());
  }

  @Test
  void aContributorSessionWithoutAPhoneMustSignInAgain() throws Exception {
    String email = account(Role.CONTRIBUTOR);
    UUID userId = accounts.findByEmail(email).orElseThrow().getId();
    var phone = new TestPhone("Moto G");
    var signedIn = SessionApi.send(port, "POST", SESSIONS, null,
        SessionApi.document("sessions", phone.login(email, PASSWORD)));
    assertEquals(201, signedIn.statusCode());

    // A session started without a phone, as older logins left them.
    jdbc.update("UPDATE identity_service.refresh_tokens SET device_id = NULL WHERE user_id = ?", userId);
    assertError(SessionApi.send(port, "POST", REFRESH, null, SessionApi.refresh(refreshValue(signedIn))),
        ErrorCode.INVALID_REFRESH_TOKEN);
  }

  private String account(Role role) {
    String email = SessionApi.accountEmail();
    writer.create("Fixture " + role, email, passwords.encode(PASSWORD), Set.of(role), UserStatus.ACTIVE);
    return email;
  }
}
