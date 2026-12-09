package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import org.springframework.web.util.UriComponentsBuilder;

record UserPageRequest(String email, Role role, int size, UUID after) {
  private static final String EMAIL = "filter[email]";
  private static final String ROLE = "filter[role]";
  private static final String SIZE = "page[size]";
  private static final String AFTER = "page[after]";
  private static final Set<String> PARAMETERS = Set.of(EMAIL, ROLE, SIZE, AFTER);

  static UserPageRequest parse(Map<String, String[]> parameters) {
    for (var parameter : parameters.entrySet()) {
      String key = parameter.getKey();
      if (!PARAMETERS.contains(key)) {
        throw JsonApiFailure.parameter(
            ErrorCode.UNSUPPORTED_QUERY_PARAMETER, key.matches("[a-zA-Z0-9_\\[\\].-]{1,64}") ? key : null);
      }
      if (parameter.getValue().length != 1) {
        throw invalid(key);
      }
    }
    String email = null;
    if (parameters.containsKey(EMAIL)) {
      email = RegistrationValidator.normalizeEmail(parameters.get(EMAIL)[0]);
      if (email == null) {
        throw invalid(EMAIL);
      }
    }
    Role role = null;
    if (parameters.containsKey(ROLE)) {
      try {
        role = Role.valueOf(parameters.get(ROLE)[0]);
      } catch (IllegalArgumentException failure) {
        throw invalid(ROLE);
      }
    }
    int size = 20;
    if (parameters.containsKey(SIZE)) {
      try {
        size = Integer.parseInt(parameters.get(SIZE)[0]);
      } catch (NumberFormatException failure) {
        throw invalid(SIZE);
      }
      if (size < 1 || size > 100) {
        throw invalid(SIZE);
      }
    }
    UUID after = null;
    if (parameters.containsKey(AFTER)) {
      after = parseUuid(parameters.get(AFTER)[0]);
      if (after == null) {
        throw invalid(AFTER);
      }
    }
    return new UserPageRequest(email, role, size, after);
  }

  static UUID parseUuid(String input) {
    try {
      UUID id = UUID.fromString(input);
      return id.toString().equalsIgnoreCase(input) ? id : null;
    } catch (IllegalArgumentException failure) {
      return null;
    }
  }

  String next(UUID cursor) {
    var builder = UriComponentsBuilder.fromPath("/api/v1/users");
    if (email != null) {
      // Use a template variable so a literal '+' in the address is encoded.
      builder.queryParam(EMAIL, "{email}");
    }
    if (role != null) {
      builder.queryParam(ROLE, role.name());
    }
    builder.queryParam(SIZE, size).queryParam(AFTER, cursor.toString());
    return builder.encode().buildAndExpand(email == null ? Map.of() : Map.of("email", email)).toUriString();
  }

  private static JsonApiFailure invalid(String parameter) {
    return JsonApiFailure.parameter(ErrorCode.INVALID_VALUE, parameter);
  }
}
