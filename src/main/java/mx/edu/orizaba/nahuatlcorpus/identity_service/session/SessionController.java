package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import mx.edu.orizaba.nahuatlcorpus.identity_service.device.DeviceLogin;
import mx.edu.orizaba.nahuatlcorpus.identity_service.device.DevicePolicy;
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
  private static final Set<String> DEVICE_FIELDS =
      Set.of("deviceId", "devicePublicKey", "deviceName", "deviceSignedAt", "deviceProof");
  private static final Set<String> LOGIN_FIELDS =
      union(Set.of("email", "password", "releaseCode"), DEVICE_FIELDS);
  private static final int MAX_PENDING_UPLOADS = 100_000;

  private final SessionService sessions;
  private final RefreshTokenService refreshTokens;
  private final JsonApi jsonApi;
  private final DevicePolicy devicePolicy;
  private final AppVersionPolicy appVersionPolicy;

  @PostMapping
  public ResponseEntity<String> login(HttpServletRequest request) throws IOException {
    appVersionPolicy.check(request.getHeader("X-App-Version"));
    var fields = attributes(request, LOGIN_FIELDS);
    String email = string(fields, "email");
    String password = string(fields, "password");
    var tokens = sessions.login(email, password, request.getRemoteAddr(), device(fields));
    return response(201, tokens);
  }

  @PostMapping("/refresh")
  public ResponseEntity<String> refresh(HttpServletRequest request) throws IOException {
    appVersionPolicy.check(request.getHeader("X-App-Version"));
    var fields = attributes(request, Set.of("refreshToken", "pendingUploads"));
    var tokens = refreshTokens.rotate(string(fields, "refreshToken"), pendingUploads(fields))
        .orElseThrow(() -> new JsonApiFailure(ErrorCode.INVALID_REFRESH_TOKEN));
    return response(200, tokens);
  }

  /** All device fields or none; none is refused once devices are required. */
  private DeviceLogin device(JsonNode fields) {
    boolean any = DEVICE_FIELDS.stream().anyMatch(fields::has);
    if (!any && !devicePolicy.required()) {
      if (fields.has("releaseCode")) {
        // Only a phone can take over from another phone.
        throw JsonApiFailure.pointer(ErrorCode.REQUIRED_FIELD, "/data/attributes");
      }
      return null;
    }
    UUID deviceUid = uuid(string(fields, "deviceId"), "deviceId");
    String publicKey = bounded(string(fields, "devicePublicKey"), "devicePublicKey", 1024);
    String name = deviceName(string(fields, "deviceName"));
    String signedAt = string(fields, "deviceSignedAt");
    String proof = bounded(string(fields, "deviceProof"), "deviceProof", 200);
    String releaseCode = fields.has("releaseCode")
        ? bounded(string(fields, "releaseCode"), "releaseCode", 300) : null;
    return new DeviceLogin(deviceUid, publicKey, name, signedAt, instant(signedAt), proof, releaseCode);
  }

  private static Integer pendingUploads(JsonNode fields) {
    var node = fields.get("pendingUploads");
    if (node == null) {
      return null;
    }
    if (!node.isIntegralNumber()) {
      throw JsonApiFailure.pointer(ErrorCode.INVALID_TYPE, "/data/attributes/pendingUploads");
    }
    if (!node.canConvertToInt() || node.intValue() < 0 || node.intValue() > MAX_PENDING_UPLOADS) {
      throw JsonApiFailure.pointer(ErrorCode.INVALID_VALUE, "/data/attributes/pendingUploads");
    }
    return node.intValue();
  }

  private static UUID uuid(String value, String field) {
    try {
      return UUID.fromString(value);
    } catch (IllegalArgumentException failure) {
      throw JsonApiFailure.pointer(ErrorCode.INVALID_VALUE, "/data/attributes/" + field);
    }
  }

  private static Instant instant(String value) {
    try {
      return Instant.parse(value);
    } catch (DateTimeParseException failure) {
      throw JsonApiFailure.pointer(ErrorCode.INVALID_VALUE, "/data/attributes/deviceSignedAt");
    }
  }

  private static String bounded(String value, String field, int max) {
    if (value.isEmpty() || value.length() > max) {
      throw JsonApiFailure.pointer(ErrorCode.INVALID_VALUE, "/data/attributes/" + field);
    }
    return value;
  }

  /** Shown to the account's owner on another phone: printable text only, 1 to 100 characters. */
  private static String deviceName(String value) {
    String name = value.strip();
    if (name.isEmpty() || name.codePointCount(0, name.length()) > 100
        || name.codePoints().anyMatch(Character::isISOControl)) {
      throw JsonApiFailure.pointer(ErrorCode.INVALID_VALUE, "/data/attributes/deviceName");
    }
    return name;
  }

  private static Set<String> union(Set<String> first, Set<String> second) {
    var all = new HashSet<>(first);
    all.addAll(second);
    return Set.copyOf(all);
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
