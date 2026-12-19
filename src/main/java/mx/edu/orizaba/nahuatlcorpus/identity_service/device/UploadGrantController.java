package mx.edu.orizaba.nahuatlcorpus.identity_service.device;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApi;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiDocument;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiMedia;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * {@code POST /api/v1/upload-grants}: a freed phone exchanges a signature made with its key for a
 * 15-minute token that only sends recordings made before it was freed.
 */
@RestController
@RequiredArgsConstructor
public class UploadGrantController {
  private static final Set<String> FIELDS = Set.of("userId", "deviceId", "signedAt", "proof");

  private final UploadGrantService grants;
  private final JsonApi jsonApi;

  @PostMapping("/api/v1/upload-grants")
  public ResponseEntity<String> grant(HttpServletRequest request) throws IOException {
    JsonApiMedia.check(request.getContentType(), String.join(",", Collections.list(request.getHeaders("Accept"))));
    byte[] body = request.getInputStream().readNBytes(65537);
    if (body.length > 65536) {
      throw new JsonApiFailure(ErrorCode.REQUEST_TOO_LARGE);
    }
    var resource = JsonApiDocument.resource(body, "upload-grants");
    if (resource.has("id")) {
      throw JsonApiFailure.pointer(ErrorCode.CLIENT_ID_NOT_SUPPORTED, "/data/id");
    }
    var attributes = JsonApiDocument.writableAttributes(resource);
    if (!FIELDS.containsAll(attributes.propertyNames())) {
      throw JsonApiFailure.pointer(ErrorCode.UNSUPPORTED_FIELD, "/data/attributes");
    }
    String signedAt = text(attributes, "signedAt");
    String proof = text(attributes, "proof");
    if (proof.isEmpty() || proof.length() > 200) {
      throw JsonApiFailure.pointer(ErrorCode.INVALID_VALUE, "/data/attributes/proof");
    }
    var grant = grants.grant(new UploadGrantService.Request(uuid(attributes, "userId"), uuid(attributes, "deviceId"),
        signedAt, instant(signedAt), proof), request.getRemoteAddr());
    var values = new LinkedHashMap<String, Object>();
    values.put("accessToken", grant.token().value());
    values.put("accessTokenExpiresAt", grant.token().expiresAt().toString());
    values.put("recordedBefore", grant.recordedBefore().toString());
    values.put("uploadsUntil", grant.uploadsUntil().toString());
    var data = Map.of("type", "upload-grants", "id", UUID.randomUUID().toString(), "attributes", values);
    return ResponseEntity.status(201)
        .header("Content-Type", JsonApiMedia.JSON_API)
        .header("Cache-Control", "no-store")
        .body(jsonApi.document(Map.of("data", data, "jsonapi", Map.of("version", "1.1"))));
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

  private static UUID uuid(JsonNode attributes, String field) {
    try {
      return UUID.fromString(text(attributes, field));
    } catch (IllegalArgumentException failure) {
      throw JsonApiFailure.pointer(ErrorCode.INVALID_VALUE, "/data/attributes/" + field);
    }
  }

  private static Instant instant(String value) {
    try {
      return Instant.parse(value);
    } catch (DateTimeParseException failure) {
      throw JsonApiFailure.pointer(ErrorCode.INVALID_VALUE, "/data/attributes/signedAt");
    }
  }
}
