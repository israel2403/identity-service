package mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration;

import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.LOGOUT;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.PASSWORD;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.REFRESH;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration.SessionApi.SESSIONS;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.http.HttpResponse;
import java.util.Map;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import org.springframework.boot.test.web.server.LocalServerPort;

public class DevicesSteps {
  private final SessionsSteps account;
  @LocalServerPort private int port;

  private HttpResponse<String> firstSession;
  private HttpResponse<String> response;

  public DevicesSteps(SessionsSteps account) {
    this.account = account;
  }

  @Given("the user is signed in on a phone named {string} holding {int} unsent recordings")
  public void signedIn(String name, int pending) throws Exception {
    var login = SessionApi.send(port, "POST", SESSIONS, null,
        SessionApi.document("sessions", new TestPhone(name).login(account.email(), PASSWORD)));
    assertEquals(201, login.statusCode());
    firstSession = SessionApi.send(port, "POST", REFRESH, null, SessionApi.document("sessions",
        Map.of("refreshToken", SessionApi.refreshValue(login), "pendingUploads", pending)));
    assertEquals(200, firstSession.statusCode());
  }

  @When("the user signs in on another phone")
  public void otherPhone() throws Exception {
    response = SessionApi.send(port, "POST", SESSIONS, null,
        SessionApi.document("sessions", new TestPhone("Samsung A15").login(account.email(), PASSWORD)));
  }

  @Then("the sign-in is refused naming {string} with {int} unsent recordings")
  public void refused(String name, int pending) {
    SessionApi.assertError(response, ErrorCode.DEVICE_IN_USE);
    var meta = SessionApi.body(response).at("/errors/0/meta");
    assertEquals(name, meta.path("deviceName").stringValue());
    assertEquals(pending, meta.path("pendingUploads").intValue());
  }

  @When("the first phone signs out")
  public void signOut() throws Exception {
    var out = SessionApi.send(port, "DELETE", LOGOUT, SessionApi.access(firstSession),
        SessionApi.refresh(SessionApi.refreshValue(firstSession)));
    assertEquals(204, out.statusCode());
  }

  @Then("the other phone is signed in")
  public void otherSignedIn() {
    assertEquals(201, response.statusCode());
  }
}
