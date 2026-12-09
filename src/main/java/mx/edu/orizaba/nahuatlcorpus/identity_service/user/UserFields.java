package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import java.util.EnumSet;
import java.util.Set;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import tools.jackson.databind.JsonNode;

final class UserFields {
  private UserFields() {}

  static Set<Role> roles(JsonNode list) {
    if (!list.isArray()) {
      throw fieldError(ErrorCode.INVALID_TYPE, "roles");
    }
    Set<Role> roles = EnumSet.noneOf(Role.class);
    for (JsonNode item : list) {
      try {
        if (!item.isString() || !roles.add(Role.valueOf(item.stringValue()))) {
          throw fieldError(ErrorCode.INVALID_VALUE, "roles");
        }
      } catch (IllegalArgumentException failure) {
        throw fieldError(ErrorCode.INVALID_VALUE, "roles");
      }
    }
    if (roles.isEmpty()) {
      throw fieldError(ErrorCode.INVALID_VALUE, "roles");
    }
    return roles;
  }

  static UserStatus status(JsonNode value) {
    try {
      return UserStatus.valueOf(string(value, "status"));
    } catch (IllegalArgumentException failure) {
      throw fieldError(ErrorCode.INVALID_VALUE, "status");
    }
  }

  static String fullname(JsonNode value) {
    String fullname = RegistrationValidator.normalizeFullname(string(value, "fullname"));
    if (fullname == null) {
      throw fieldError(ErrorCode.INVALID_VALUE, "fullname");
    }
    return fullname;
  }

  static String variant(JsonNode value) {
    if (value.isNull()) {
      return null;
    }
    String variant = string(value, "defaultVariant");
    if (!variant.matches("[A-Za-z0-9_.-]{1,64}")) {
      throw fieldError(ErrorCode.INVALID_VALUE, "defaultVariant");
    }
    return variant;
  }

  private static String string(JsonNode value, String field) {
    if (!value.isString()) {
      throw fieldError(ErrorCode.INVALID_TYPE, field);
    }
    return value.stringValue();
  }

  private static JsonApiFailure fieldError(ErrorCode code, String field) {
    return JsonApiFailure.pointer(code, "/data/attributes/" + field);
  }
}
