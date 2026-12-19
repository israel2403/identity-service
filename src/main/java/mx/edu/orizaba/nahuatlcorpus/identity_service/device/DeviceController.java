package mx.edu.orizaba.nahuatlcorpus.identity_service.device;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * {@code GET /api/v1/users/{id}/devices}: the account's phones (ADMIN, or the account itself).
 * {@code PATCH /api/v1/devices/{id}} with {@code status: "RELEASED"} and a {@code releaseNote}: ADMIN
 * frees a lost, broken or stolen phone.
 */
@RestController
@RequiredArgsConstructor
public class DeviceController {
  private static final int MAX_NOTE = 500;

  private final DeviceAdminService devices;
  private final JsonApi jsonApi;

  @GetMapping("/api/v1/users/{id}/devices")
  public ResponseEntity<String> list(@PathVariable("id") String id, HttpServletRequest request) {
    JsonApiMedia.checkAccept(accept(request));
    var actor = CurrentUser.from(request.getUserPrincipal());
    var items = devices.list(actor, uuid(id)).stream().map(DeviceView::resource).toList();
    return document(items);
  }

  @PatchMapping("/api/v1/devices/{id}")
  public ResponseEntity<String> release(@PathVariable("id") String id, HttpServletRequest request)
      throws IOException {
    JsonApiMedia.check(request.getContentType(), accept(request));
    var actor = CurrentUser.from(request.getUserPrincipal());
    UUID target = uuid(id);
    byte[] body = request.getInputStream().readNBytes(65537);
    if (body.length > 65536) {
      throw new JsonApiFailure(ErrorCode.REQUEST_TOO_LARGE);
    }
    var resource = JsonApiDocument.resource(body, DeviceView.TYPE);
    var attributes = JsonApiDocument.writableAttributes(resource);
    JsonApiDocument.require(resource.path("id").isString(), "/data");
    if (!target.equals(parse(resource.path("id").stringValue()))) {
      throw JsonApiFailure.pointer(ErrorCode.RESOURCE_TYPE_CONFLICT, "/data/id");
    }
    if (!Set.of("status", "releaseNote", "keepUploads").containsAll(attributes.propertyNames())) {
      throw JsonApiFailure.pointer(ErrorCode.UNSUPPORTED_FIELD, "/data/attributes");
    }
    if (!"RELEASED".equals(text(attributes, "status"))) {
      throw JsonApiFailure.pointer(ErrorCode.INVALID_VALUE, "/data/attributes/status");
    }
    boolean keepUploads = true;
    if (attributes.has("keepUploads")) {
      if (!attributes.get("keepUploads").isBoolean()) {
        throw JsonApiFailure.pointer(ErrorCode.INVALID_TYPE, "/data/attributes/keepUploads");
      }
      keepUploads = attributes.get("keepUploads").booleanValue();
    }
    return document(devices.release(actor, target, note(text(attributes, "releaseNote")), keepUploads).resource());
  }

  /** Why the phone was freed, kept for the audit: printable text and line breaks, 3 to 500 characters. */
  private static String note(String value) {
    String note = value.strip();
    int length = note.codePointCount(0, note.length());
    if (length < 3 || length > MAX_NOTE
        || note.codePoints().anyMatch(c -> Character.isISOControl(c) && c != '\n')) {
      throw JsonApiFailure.pointer(ErrorCode.INVALID_VALUE, "/data/attributes/releaseNote");
    }
    return note;
  }

  private static String text(JsonNode attributes, String field) {
    var node = attributes.get(field);
    if (node == null) {
      throw JsonApiFailure.pointer(ErrorCode.REQUIRED_FIELD, "/data/attributes");
    }
    if (!node.isString()) {
      throw JsonApiFailure.pointer(ErrorCode.INVALID_TYPE, "/data/attributes/" + field);
    }
    return node.stringValue();
  }

  private static UUID uuid(String path) {
    UUID id = parse(path);
    if (id == null) {
      throw new JsonApiFailure(ErrorCode.RESOURCE_NOT_FOUND);
    }
    return id;
  }

  private static UUID parse(String value) {
    try {
      var id = UUID.fromString(value);
      return id.toString().equals(value.toLowerCase(Locale.ROOT)) ? id : null;
    } catch (IllegalArgumentException failure) {
      return null;
    }
  }

  private ResponseEntity<String> document(Object data) {
    return ResponseEntity.ok()
        .header("Content-Type", JsonApiMedia.JSON_API)
        .header("Cache-Control", "no-store")
        .header("Vary", "Accept")
        .body(jsonApi.document(Map.of("data", data, "jsonapi", Map.of("version", "1.1"))));
  }

  private static String accept(HttpServletRequest request) {
    return String.join(",", Collections.list(request.getHeaders("Accept")));
  }
}
