package mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration;

import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.PASSWORD;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.REFRESH;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.SESSIONS;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.assertError;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.refreshValue;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountRepository;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountWriter;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.integration.RegistrationApiTestConfiguration;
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

/** Once every phone runs an app that names itself, sessions without a phone stop. */
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "identity.devices.required=true")
@Import(RegistrationApiTestConfiguration.class)
class DevicesRequiredIT {
  @Autowired UserAccountWriter writer;
  @Autowired UserAccountRepository accounts;
  @Autowired PasswordEncoder passwords;
  @Autowired JdbcTemplate jdbc;
  @LocalServerPort int port;

  @DynamicPropertySource
  static void keys(DynamicPropertyRegistry registry) {
    SessionApi.keys(registry);
  }

  @Test
  void loginsMustNameAPhoneAndOlderSessionsMustSignInAgain() throws Exception {
    accounts.deleteAllInBatch();
    String email = SessionApi.accountEmail();
    UUID userId = writer.create("Fixture contributor", email, passwords.encode(PASSWORD)).id();

    var legacy = SessionApi.send(port, "POST", SESSIONS, null, SessionApi.login(email, PASSWORD));
    assertError(legacy, ErrorCode.REQUIRED_FIELD);

    var phone = new TestPhone("Moto G");
    var signedIn = SessionApi.send(port, "POST", SESSIONS, null,
        SessionApi.document("sessions", phone.login(email, PASSWORD)));
    assertEquals(201, signedIn.statusCode());
    assertEquals(200, SessionApi.send(port, "POST", REFRESH, null,
        SessionApi.refresh(refreshValue(signedIn))).statusCode());

    // A session from before phones were registered, as the migration leaves them.
    var again = SessionApi.send(port, "POST", SESSIONS, null,
        SessionApi.document("sessions", phone.login(email, PASSWORD)));
    jdbc.update("UPDATE identity_service.refresh_tokens SET device_id = NULL WHERE user_id = ?", userId);
    assertError(SessionApi.send(port, "POST", REFRESH, null, SessionApi.refresh(refreshValue(again))),
        ErrorCode.INVALID_REFRESH_TOKEN);
  }
}
