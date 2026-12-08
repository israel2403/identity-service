package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApi;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiDocument;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiMedia;
import mx.edu.orizaba.nahuatlcorpus.identity_service.security.CurrentUser;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {
  private final UserService users;
  private final JsonApi jsonApi;

  @GetMapping
  public ResponseEntity<String> list(HttpServletRequest request) {
    JsonApiMedia.checkAccept(accept(request));
    var page = users.list(UserPageRequest.parse(request.getParameterMap()));
    return document(page.users().stream().map(UserView::resource).toList(), page.next());
  }

  @GetMapping("/me")
  public ResponseEntity<String> me(HttpServletRequest request) {
    JsonApiMedia.checkAccept(accept(request));
    var actor = CurrentUser.from(request.getUserPrincipal());
    return document(users.get(actor, actor.id()).resource(), null);
  }

  @GetMapping("/{id}")
  public ResponseEntity<String> get(@PathVariable("id") String id, HttpServletRequest request) {
    JsonApiMedia.checkAccept(accept(request));
    return document(users.get(CurrentUser.from(request.getUserPrincipal()), resourceId(id)).resource(), null);
  }

  @PatchMapping("/{id}")
  public ResponseEntity<String> patch(@PathVariable("id") String id, HttpServletRequest request)
      throws IOException {
    JsonApiMedia.check(request.getContentType(), accept(request));
    var actor = CurrentUser.from(request.getUserPrincipal());
    var target = resourceId(id);
    if (!UserPolicy.canRead(actor.id(), actor.admin(), target)) {
      throw new JsonApiFailure(ErrorCode.RESOURCE_NOT_FOUND);
    }
    byte[] body = request.getInputStream().readNBytes(65537);
    if (body.length > 65536) {
      throw new JsonApiFailure(ErrorCode.REQUEST_TOO_LARGE);
    }
    var resource = JsonApiDocument.resource(body, "users");
    var attributes = JsonApiDocument.writableAttributes(resource);
    var bodyId = resource.path("id");
    JsonApiDocument.require(bodyId.isString(), "/data");
    if (!target.equals(UserPageRequest.parseUuid(bodyId.stringValue()))) {
      throw JsonApiFailure.pointer(ErrorCode.RESOURCE_TYPE_CONFLICT, "/data/id");
    }
    var version = resource.path("meta").path("version");
    JsonApiDocument.require(version.isIntegralNumber() && version.canConvertToInt()
        && version.intValue() >= 0, resource.has("meta") ? "/data/meta" : "/data");
    return document(users.update(actor, target, version.intValue(), attributes).resource(), null);
  }

  private static UUID resourceId(String path) {
    UUID id = UserPageRequest.parseUuid(path);
    if (id == null) {
      throw new JsonApiFailure(ErrorCode.RESOURCE_NOT_FOUND);
    }
    return id;
  }

  private ResponseEntity<String> document(Object data, String next) {
    var version = Map.of("version", "1.1");
    var payload = next == null ? Map.of("data", data, "jsonapi", version)
        : Map.of("data", data, "jsonapi", version, "links", Map.of("next", next));
    return ResponseEntity.ok()
        .header("Content-Type", JsonApiMedia.JSON_API)
        .header("Cache-Control", "no-store")
        .header("Vary", "Accept")
        .body(jsonApi.document(payload));
  }

  private static String accept(HttpServletRequest request) {
    return String.join(",", Collections.list(request.getHeaders("Accept")));
  }
}
