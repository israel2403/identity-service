package mx.edu.orizaba.nahuatlcorpus.identity_service.user.adminapi;

import static mx.edu.orizaba.nahuatlcorpus.identity_service.user.adminapi.AdminApiSupport.USERS;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.user.adminapi.AdminApiSupport.assertError;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.Role;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountRepository;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountWriter;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserStatus;
import org.springframework.boot.test.web.server.LocalServerPort;

public class UsersAdminSteps {
  private final UserAccountRepository accounts;
  private final UserAccountWriter writer;

  @LocalServerPort private int port;

  private UUID admin;
  private UUID contributor;
  private HttpResponse<String> response;

  public UsersAdminSteps(UserAccountRepository accounts, UserAccountWriter writer) {
    this.accounts = accounts;
    this.writer = writer;
  }

  @Given("a synthetic administrator and contributor")
  public void accounts() {
    accounts.deleteAllInBatch();
    admin = writer.create("Fixture admin", "admin@example.invalid", "encoded-placeholder",
        Set.of(Role.ADMIN), UserStatus.ACTIVE).id();
    contributor = writer.create("Fixture contributor", "contributor@example.invalid", "encoded-placeholder").id();
  }

  @When("the administrator registers a specialist")
  public void create() throws Exception {
    response = AdminApiSupport.send(port, "POST", USERS, AdminApiSupport.jwt().sign(admin, 0, Role.ADMIN),
        AdminApiSupport.resource(Map.of("fullname", "Fixture specialist", "email", "specialist@example.invalid",
            "password", "Synthetic Cucumber passphrase", "roles", List.of("SPECIALIST"))));
  }

  @Then("the created user resource has the specialist role")
  public void created() {
    assertEquals(201, response.statusCode());
    assertEquals("SPECIALIST", AdminApiSupport.json(response).at("/data/attributes/roles/0").stringValue());
  }

  @When("the contributor requests the administrator's account")
  public void readOther() throws Exception {
    response = AdminApiSupport.send(port, "GET", USERS + "/" + admin,
        AdminApiSupport.jwt().sign(contributor, 0, Role.CONTRIBUTOR), null);
  }

  @Then("the account is hidden behind a JSON API not found error")
  public void hidden() {
    assertError(response, ErrorCode.RESOURCE_NOT_FOUND);
  }
}
