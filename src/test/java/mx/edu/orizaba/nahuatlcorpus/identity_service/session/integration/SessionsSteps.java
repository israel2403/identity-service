package mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration;

import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.PASSWORD;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.REFRESH;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.SESSIONS;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.http.HttpResponse;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountWriter;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;

public class SessionsSteps {
  private final UserAccountWriter writer;
  private final PasswordEncoder passwords;
  @LocalServerPort private int port;

  private String email;
  private String original;
  private String replacement;
  private HttpResponse<String> response;

  public SessionsSteps(UserAccountWriter writer, PasswordEncoder passwords) {
    this.writer = writer;
    this.passwords = passwords;
  }

  @Given("a synthetic user with a known password")
  public void user() {
    email = SessionApi.accountEmail();
    writer.create("Fixture contributor", email, passwords.encode(PASSWORD));
  }

  String email() {
    return email;
  }

  @When("the user logs in and rotates the refresh token")
  public void rotate() throws Exception {
    var login = SessionApi.send(port, "POST", SESSIONS, null, SessionApi.login(email, PASSWORD));
    assertEquals(201, login.statusCode());
    original = SessionApi.refreshValue(login);
    var rotated = SessionApi.send(port, "POST", REFRESH, null, SessionApi.refresh(original));
    assertEquals(200, rotated.statusCode());
    replacement = SessionApi.refreshValue(rotated);
  }

  @When("the original refresh token is reused")
  public void replay() throws Exception {
    response = SessionApi.send(port, "POST", REFRESH, null, SessionApi.refresh(original));
  }

  @Then("both refresh tokens are rejected")
  public void rejected() throws Exception {
    SessionApi.assertError(response, ErrorCode.INVALID_REFRESH_TOKEN);
    SessionApi.assertError(
        SessionApi.send(port, "POST", REFRESH, null, SessionApi.refresh(replacement)),
        ErrorCode.INVALID_REFRESH_TOKEN);
  }
}
