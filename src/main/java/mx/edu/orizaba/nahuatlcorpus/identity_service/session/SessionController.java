package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Collections;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApi;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiDocument;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiMedia;
import mx.edu.orizaba.nahuatlcorpus.identity_service.security.CurrentUser;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/sessions")
@RequiredArgsConstructor
class SessionController {
  private final SessionService sessions;
  private final RefreshTokenService refreshTokens;
  private final JsonApi jsonApi;

  @PostMapping
  public ResponseEntity<String> login(HttpServletRequest request) throws IOException {
    var fields = attributes(request, Set.of("email", "password"));
    var tokens = sessions.login(
        string(fields, "email"), string(fields, "password"), request.getRemoteAddr());
    return response(201, tokens);
  }

  @PostMapping("/refresh")
  public ResponseEntity<String> refresh(HttpServletRequest request) throws IOException {
    var fields = attributes(request, Set.of("refreshToken"));
    var tokens = refreshTokens.rotate(string(fields, "refreshToken"))
        .orElseThrow(() -> new JsonApiFailure(ErrorCode.INVALID_REFRESH_TOKEN));
    return response(200, tokens);
  }

  @DeleteMapping("/current")
  public ResponseEntity<Void> logout(HttpServletRequest request) throws IOException {
    var fields = attributes(request, Set.of("refreshToken"));
    var actor = CurrentUser.from(request.getUserPrincipal());
    refreshTokens.logout(actor.id(), string(fields, "refreshToken"));
    return ResponseEntity.noContent().header("Cache-Control", "no-store").build();
  }

  private static JsonNode attributes(HttpServletRequest request, Set<String> allowed) throws IOException {
    JsonApiMedia.check(
        request.getContentType(), String.join(",", Collections.list(request.getHeaders("Accept"))));
    byte[] body = request.getInputStream().readNBytes(65537);
    if (body.length > 65536) {
      throw new JsonApiFailure(ErrorCode.REQUEST_TOO_LARGE);
    }
    var resource = JsonApiDocument.resource(body, "sessions");
    if (resource.has("id")) {
      throw JsonApiFailure.pointer(ErrorCode.CLIENT_ID_NOT_SUPPORTED, "/data/id");
    }
    var attributes = JsonApiDocument.writableAttributes(resource);
    if (!allowed.containsAll(attributes.propertyNames())) {
      throw JsonApiFailure.pointer(ErrorCode.UNSUPPORTED_FIELD, "/data/attributes");
    }
    return attributes;
  }

  private static String string(JsonNode attributes, String field) {
    var node = attributes.get(field);
    if (node == null) {
      throw JsonApiFailure.pointer(ErrorCode.REQUIRED_FIELD, "/data/attributes");
    }
    if (!node.isString()) {
      throw JsonApiFailure.pointer(ErrorCode.INVALID_TYPE, "/data/attributes/" + field);
    }
    return node.stringValue();
  }

  private ResponseEntity<String> response(int status, SessionTokens tokens) {
    return ResponseEntity.status(status)
        .header("Content-Type", JsonApiMedia.JSON_API)
        .header("Cache-Control", "no-store")
        .header("Vary", "Accept")
        .body(jsonApi.document(tokens.document()));
  }
}
