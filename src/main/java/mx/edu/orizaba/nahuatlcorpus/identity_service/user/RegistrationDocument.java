package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiDocument;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import tools.jackson.databind.JsonNode;

final class RegistrationDocument {
  private static final Set<String> FIELDS = Set.of("fullname", "email", "password");

  private RegistrationDocument() {}

  static Map<String, Object> attributes(byte[] body) {
    try {
      return fields(userAttributes(body), false);
    } catch (JsonApiFailure failure) {
      if (failure.code() == ErrorCode.ROLE_ASSIGNMENT_FORBIDDEN) {
        throw failure;
      }
      throw new RegistrationHttpFailure(
          failure.code().status(), failure.code().name(), failure.sourceValue());
    }
  }

  static JsonNode userAttributes(byte[] body) {
    var resource = JsonApiDocument.resource(body, "users");
    if (resource.has("id")) {
      throw JsonApiFailure.pointer(ErrorCode.CLIENT_ID_NOT_SUPPORTED, "/data/id");
    }
    return JsonApiDocument.writableAttributes(resource);
  }

  static Map<String, Object> fields(JsonNode attributes, boolean canAssignAccess) {
    Map<String, Object> result = new HashMap<>();
    for (String name : attributes.propertyNames()) {
      if (name.equals("roles") || name.equals("status")) {
        if (!canAssignAccess) {
          throw JsonApiFailure.pointer(ErrorCode.ROLE_ASSIGNMENT_FORBIDDEN, "/data/attributes/" + name);
        }
      } else if (!FIELDS.contains(name)) {
        throw JsonApiFailure.pointer(ErrorCode.UNSUPPORTED_FIELD, "/data/attributes");
      } else {
        JsonNode value = attributes.get(name);
        result.put(name, value.isString() ? value.stringValue() : null);
      }
    }
    return result;
  }
}
