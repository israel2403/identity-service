package mx.edu.orizaba.nahuatlcorpus.identity_service.user.adminapi;

import static mx.edu.orizaba.nahuatlcorpus.identity_service.user.adminapi.AdminApiSupport.USERS;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.user.adminapi.AdminApiSupport.assertError;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.user.adminapi.AdminApiSupport.json;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.user.adminapi.AdminApiSupport.jwt;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.user.adminapi.AdminApiSupport.patch;
import static mx.edu.orizaba.nahuatlcorpus.identity_service.user.adminapi.AdminApiSupport.resource;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiMedia;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(RegistrationApiTestConfiguration.class)
class UsersAdminIT {
  private static final String RAW = "Synthetic admin fixture passphrase";

  @Autowired UserAccountWriter writer;
  @Autowired UserAccountRepository accounts;
  @LocalServerPort int port;

  private UUID admin;
  private UUID contributor;
  private String adminToken;
  private String contributorToken;

  @DynamicPropertySource
  static void key(DynamicPropertyRegistry registry) {
    AdminApiSupport.configureKey(registry);
  }

  @BeforeEach
  void setup() {
    accounts.deleteAllInBatch();
    admin = writer.create("Fixture admin", "admin@example.invalid", "encoded-placeholder",
        Set.of(Role.ADMIN), UserStatus.ACTIVE).id();
    contributor = writer.create("Fixture contributor", "contributor@example.invalid", "encoded-placeholder").id();
    adminToken = jwt().sign(admin, 0, Role.ADMIN);
    contributorToken = jwt().sign(contributor, 0, Role.CONTRIBUTOR);
  }

  @Test
  void adminCreatesSpecialistAndReadsResource() throws Exception {
    var response = send("POST", USERS, adminToken, resource(Map.of(
        "fullname", "Fixture specialist", "email", "specialist@example.invalid", "password", RAW,
        "roles", List.of("SPECIALIST"), "status", "DISABLED")));
    assertEquals(201, response.statusCode());
    var data = json(response).path("data");
    var id = UUID.fromString(data.path("id").stringValue());
    assertEquals("users", data.path("type").stringValue());
    assertEquals("SPECIALIST", data.at("/attributes/roles/0").stringValue());
    assertEquals("DISABLED", data.at("/attributes/status").stringValue());
    assertTrue(data.at("/attributes/createdAt").isString());
    assertEquals(0, data.at("/meta/version").intValue());
    assertEquals(USERS + "/" + id, response.headers().firstValue("Location").orElseThrow());
    assertFalse(response.body().contains(RAW));
    assertEquals(data, json(send("GET", USERS + "/" + id, adminToken, null)).path("data"));
    assertError(send("GET", USERS + "/me", jwt().sign(id, 0, Role.SPECIALIST), null),
        ErrorCode.AUTHENTICATION_REQUIRED);
  }

  @Test
  void anonymousRegistrationCannotSetRoleOrStatusAndPersistsContributor() throws Exception {
    for (String field : List.of("roles", "status")) {
      var error = assertError(send("POST", USERS, null, resource(Map.of(field, "ADMIN"))),
          ErrorCode.ROLE_ASSIGNMENT_FORBIDDEN);
      assertEquals("/data/attributes/" + field, error.at("/source/pointer").stringValue());
    }
    var response = send("POST", USERS, null, resource(Map.of(
        "fullname", "Fixture public", "email", "public@example.invalid", "password", RAW)));
    assertEquals(201, response.statusCode());
    var id = UUID.fromString(json(response).at("/data/id").stringValue());
    var publicView = json(send("GET", USERS + "/" + id, adminToken, null));
    assertEquals("CONTRIBUTOR", publicView.at("/data/attributes/roles/0").stringValue());
  }

  @Test
  void resolvesSelfAndHidesOtherUsers() throws Exception {
    var own = send("GET", USERS + "/me", contributorToken, null);
    assertEquals(200, own.statusCode());
    assertEquals(contributor.toString(), json(own).at("/data/id").stringValue());
    assertEquals(json(own), json(send("GET", USERS + "/" + contributor, contributorToken, null)));
    assertError(send("GET", USERS + "/" + admin, contributorToken, null), ErrorCode.RESOURCE_NOT_FOUND);
    assertError(send("GET", USERS + "/not-a-uuid", adminToken, null), ErrorCode.RESOURCE_NOT_FOUND);
    assertError(send("GET", USERS + "/" + UUID.randomUUID(), adminToken, null), ErrorCode.RESOURCE_NOT_FOUND);
    assertError(send("GET", USERS, contributorToken, null), ErrorCode.INSUFFICIENT_ROLE);
    var missing = send("GET", USERS + "/me", null, null);
    assertError(missing, ErrorCode.AUTHENTICATION_REQUIRED);
    assertEquals("Bearer", missing.headers().firstValue("WWW-Authenticate").orElseThrow());
    assertError(send("POST", USERS, "synthetic-invalid-jwt", resource(Map.of())),
        ErrorCode.AUTHENTICATION_REQUIRED);
  }

  @Test
  void listsFilteredUsersAndContinuesById() throws Exception {
    var response = send("GET", USERS + "?page%5Bsize%5D=1", adminToken, null);
    assertEquals(200, response.statusCode());
    var first = json(response);
    assertEquals(1, first.path("data").size());
    String next = first.at("/links/next").stringValue();
    var second = json(send("GET", next, adminToken, null));
    assertEquals(1, second.path("data").size());
    assertFalse(second.has("links"));
    assertEquals(Set.of(admin.toString(), contributor.toString()),
        Set.of(first.at("/data/0/id").stringValue(), second.at("/data/0/id").stringValue()));

    var filtered = json(send("GET",
        USERS + "?filter%5Brole%5D=CONTRIBUTOR&filter%5Bemail%5D=CONTRIBUTOR%40example.invalid",
        adminToken, null));
    assertEquals(1, filtered.path("data").size());
    assertEquals(contributor.toString(), filtered.at("/data/0/id").stringValue());
    var bad = assertError(send("GET", USERS + "?page%5Bbefore%5D=0", adminToken, null),
        ErrorCode.UNSUPPORTED_QUERY_PARAMETER);
    assertEquals("page[before]", bad.at("/source/parameter").stringValue());
    assertError(send("GET", USERS + "?page%5Bsize%5D=101", adminToken, null),
        ErrorCode.INVALID_VALUE);
  }

  @Test
  void updatesProfileChecksVersionAndInvalidatesOldRoleTokens() throws Exception {
    String path = USERS + "/" + contributor;
    var own = send("PATCH", path, contributorToken,
        patch(contributor, 0, Map.of("fullname", "Renamed", "defaultVariant", "zongolica-ver")));
    assertEquals(200, own.statusCode());
    assertEquals("Renamed", json(own).at("/data/attributes/fullname").stringValue());
    assertEquals(1, json(own).at("/data/meta/version").intValue());
    assertError(send("PATCH", path, contributorToken, patch(contributor, 0, Map.of("fullname", "Stale"))),
        ErrorCode.VERSION_CONFLICT);
    assertError(send("PATCH", path, contributorToken, patch(contributor, 1, Map.of("roles", List.of("ADMIN")))),
        ErrorCode.INSUFFICIENT_ROLE);
    assertError(send("PATCH", path, adminToken, patch(contributor, 1, Map.of("defaultVariant", "other"))),
        ErrorCode.INSUFFICIENT_ROLE);

    var changed = send("PATCH", path, adminToken, patch(contributor, 1, Map.of("roles", List.of("SPECIALIST"))));
    assertEquals(200, changed.statusCode());
    assertEquals(2, json(changed).at("/data/meta/version").intValue());
    assertError(send("GET", USERS + "/me", contributorToken, null), ErrorCode.AUTHENTICATION_REQUIRED);
    var freshToken = jwt().sign(contributor, 1, Role.SPECIALIST);
    assertEquals(200, send("GET", USERS + "/me", freshToken, null).statusCode());

    assertEquals(200, send("PATCH", path, adminToken,
        patch(contributor, 2, Map.of("status", "DISABLED"))).statusCode());
    assertError(send("GET", USERS + "/me", freshToken, null), ErrorCode.AUTHENTICATION_REQUIRED);
    assertError(send("GET", USERS + "/me", jwt().sign(contributor, 2, Role.SPECIALIST), null),
        ErrorCode.AUTHENTICATION_REQUIRED);
  }

  @Test
  void enforcesMediaTypeDocumentShapeAndWritableFields() throws Exception {
    String path = USERS + "/" + contributor;
    assertError(AdminApiSupport.send(port, "PATCH", path, contributorToken, "{", "application/json",
        JsonApiMedia.JSON_API), ErrorCode.UNSUPPORTED_MEDIA_TYPE);
    assertError(AdminApiSupport.send(port, "GET", path, contributorToken, null, JsonApiMedia.JSON_API,
        "application/json"), ErrorCode.NOT_ACCEPTABLE);
    assertError(send("PATCH", path, contributorToken, "{"), ErrorCode.MALFORMED_JSON);
    assertError(send("PATCH", path, contributorToken, patch(admin, 0, Map.of("fullname", "Different id"))),
        ErrorCode.RESOURCE_TYPE_CONFLICT);
    assertError(send("PATCH", path, contributorToken, patch(contributor, 0, Map.of("email", "other@example.invalid"))),
        ErrorCode.UNSUPPORTED_FIELD);
    assertError(send("PATCH", path, contributorToken, patch(contributor, 0, Map.of("fullname", ""))),
        ErrorCode.INVALID_VALUE);
  }

  private HttpResponse<String> send(String method, String path, String token, String body) throws Exception {
    return AdminApiSupport.send(port, method, path, token, body);
  }
}
