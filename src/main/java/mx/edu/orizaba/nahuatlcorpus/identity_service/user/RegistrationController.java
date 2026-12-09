package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApi;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiMedia;
import mx.edu.orizaba.nahuatlcorpus.identity_service.security.CurrentUser;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class RegistrationController {
  private final RegistrationService registration;
  private final JsonApi jsonApi;

  // The exact GET mapping in UserController takes precedence over this legacy method guard.
  @RequestMapping("/api/v1/users")
  public ResponseEntity<String> register(HttpServletRequest request) throws IOException {
    if (!"POST".equals(request.getMethod())) {
      throw new RegistrationHttpFailure(405, "METHOD_NOT_ALLOWED", null);
    }
    boolean admin = UserPolicy.canAssignAccess(CurrentUser.from(request.getUserPrincipal()).admin());
    String accept = String.join(",", Collections.list(request.getHeaders("Accept")));
    if (admin) {
      JsonApiMedia.check(request.getContentType(), accept);
    } else {
      RegistrationMedia.check(request.getContentType(), accept);
    }
    byte[] body = request.getInputStream().readNBytes(65537);
    if (body.length > 65536) {
      if (admin) {
        throw new JsonApiFailure(ErrorCode.REQUEST_TOO_LARGE);
      }
      throw new RegistrationHttpFailure(413, "REQUEST_TOO_LARGE", null);
    }
    var response = ResponseEntity.status(201)
        .header("Content-Type", RegistrationMedia.JSON_API)
        .header("Cache-Control", "no-store")
        .header("Vary", "Accept");
    if (!admin) {
      return response.body(jsonApi.created(registration.register(RegistrationDocument.attributes(body))));
    }

    var attributes = RegistrationDocument.userAttributes(body);
    var fields = RegistrationDocument.fields(attributes, true);
    var roles = attributes.has("roles") ? UserFields.roles(attributes.get("roles")) : Set.of(Role.CONTRIBUTOR);
    var status = attributes.has("status") ? UserFields.status(attributes.get("status")) : UserStatus.ACTIVE;
    var created = registration.registerPrivileged(fields, roles, status);
    return response
        .header("Location", created.selfLink())
        .body(jsonApi.document(Map.of("data", created.resource(), "jsonapi", Map.of("version", "1.1"))));
  }
}
