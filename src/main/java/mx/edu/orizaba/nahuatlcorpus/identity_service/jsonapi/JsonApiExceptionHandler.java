package mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi;

import com.toedter.spring.hateoas.jsonapi.JsonApiError;
import com.toedter.spring.hateoas.jsonapi.JsonApiErrors;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import mx.edu.orizaba.nahuatlcorpus.identity_service.security.CurrentUser;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.DuplicateEmailException;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.RegistrationHttpFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.RegistrationMediaException;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.RegistrationValidationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
@RequiredArgsConstructor
public class JsonApiExceptionHandler {
  private static final Logger LOG = LoggerFactory.getLogger(JsonApiExceptionHandler.class);

  private final JsonApi jsonApi;

  @ExceptionHandler(RegistrationMediaException.class)
  public ResponseEntity<String> media(RegistrationMediaException failure) {
    return switch (failure.header()) {
      case CONTENT_TYPE -> response(415, errors(error(415, "UNSUPPORTED_MEDIA_TYPE", null, null)));
      case ACCEPT -> response(406, errors(error(406, "NOT_ACCEPTABLE", null, null)));
    };
  }

  @ExceptionHandler(RegistrationHttpFailure.class)
  public ResponseEntity<String> requestFailure(RegistrationHttpFailure failure) {
    var result =
        response(
            failure.status(), errors(error(failure.status(), failure.code(), failure.pointer(), null)));
    if (failure.status() == 405) {
      return ResponseEntity.status(405)
          .headers(result.getHeaders())
          .header("Allow", "POST")
          .body(result.getBody());
    }
    return result;
  }

  @ExceptionHandler(RegistrationValidationException.class)
  public ResponseEntity<String> validation(RegistrationValidationException failure) {
    JsonApiErrors items = JsonApiErrors.create();
    for (var violation : failure.violations()) {
      boolean missing = "REQUIRED_FIELD".equals(violation.code());
      items.withError(
          error(
              422,
              violation.code(),
              missing ? "/data/attributes" : "/data/attributes/" + violation.field(),
              missing ? violation.field() : null));
    }
    return response(422, items);
  }

  @ExceptionHandler(DuplicateEmailException.class)
  public ResponseEntity<String> duplicate(DuplicateEmailException failure) {
    return response(
        409, errors(error(409, "EMAIL_ALREADY_REGISTERED", "/data/attributes/email", null)));
  }

  @ExceptionHandler(JsonApiFailure.class)
  public ResponseEntity<String> apiFailure(JsonApiFailure failure) {
    var result = response(failure.code().status(), failureDocument(failure));
    if (failure.retryAfter() == null) {
      return result;
    }
    return ResponseEntity.status(result.getStatusCode())
        .headers(result.getHeaders())
        .header(HttpHeaders.RETRY_AFTER, failure.retryAfter().toString())
        .body(result.getBody());
  }

  @ExceptionHandler(JsonApiValidationFailure.class)
  public ResponseEntity<String> validationFailures(JsonApiValidationFailure failure) {
    var items = failure.failures();
    int status = items.stream().anyMatch(item -> item.code().status() == 400) ? 400 : 422;
    return response(status, errorDocument(items.stream().map(this::errorItem).toList()));
  }

  public String failureDocument(JsonApiFailure failure) {
    return errorDocument(List.of(errorItem(failure)));
  }

  private String errorDocument(List<Map<String, Object>> errors) {
    return jsonApi.document(Map.of("errors", errors, "jsonapi", Map.of("version", "1.1")));
  }

  private Map<String, Object> errorItem(JsonApiFailure failure) {
    ErrorCode code = failure.code();
    var error = new LinkedHashMap<String, Object>();
    String id = UUID.randomUUID().toString();
    error.put("id", id);
    error.put("status", Integer.toString(code.status()));
    error.put("code", code.name());
    error.put("title", code.title());
    if (code == ErrorCode.INTERNAL_ERROR) {
      LOG.error("Identity request failed (error id {})", id);
    } else {
      error.put("detail", code.title() + ".");
    }
    if (failure.sourceValue() != null) {
      error.put("source", Map.of(failure.sourceMember(), failure.sourceValue()));
    }
    if (failure.meta() != null) {
      error.put("meta", failure.meta());
    }
    return error;
  }

  @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
  public ResponseEntity<String> notFound() {
    return apiFailure(new JsonApiFailure(ErrorCode.RESOURCE_NOT_FOUND));
  }

  @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
  public ResponseEntity<String> unsupportedMethod(HttpRequestMethodNotSupportedException failure) {
    var result = apiFailure(new JsonApiFailure(ErrorCode.METHOD_NOT_ALLOWED));
    return ResponseEntity.status(result.getStatusCode())
        .headers(result.getHeaders())
        .header(HttpHeaders.ALLOW, failure.getHeaders().getFirst(HttpHeaders.ALLOW))
        .body(result.getBody());
  }

  @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
  public ResponseEntity<String> notAcceptable() {
    return apiFailure(new JsonApiFailure(ErrorCode.NOT_ACCEPTABLE));
  }

  @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
  public ResponseEntity<String> unsupportedMediaType() {
    return apiFailure(new JsonApiFailure(ErrorCode.UNSUPPORTED_MEDIA_TYPE));
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<String> unexpectedRequest(Exception failure, HttpServletRequest request) {
    if ("POST".equals(request.getMethod()) && "/api/v1/users".equals(request.getRequestURI())
        && !CurrentUser.from(request.getUserPrincipal()).admin()) {
      return unexpected(failure);
    }
    return apiFailure(new JsonApiFailure(ErrorCode.INTERNAL_ERROR));
  }

  public ResponseEntity<String> unexpected(Exception failure) {
    // Never log the exception or serialize its message, cause or stack trace.
    // An optional metric may use only a fixed event label.
    return response(500, errors(error(500, "INTERNAL_ERROR", null, null)));
  }

  private ResponseEntity<String> response(int status, JsonApiErrors errors) {
    return response(status, jsonApi.errors(errors));
  }

  private static ResponseEntity<String> response(int status, String body) {
    return ResponseEntity.status(status)
        .header("Content-Type", JsonApiMedia.JSON_API)
        .header("Cache-Control", "no-store")
        .header("Vary", "Accept")
        .body(body);
  }

  public static JsonApiErrors errors(JsonApiError error) {
    return JsonApiErrors.create().withError(error);
  }

  public static JsonApiError error(int status, String code, String pointer, String field) {
    String detail =
        switch (code) {
          case "REQUIRED_FIELD" -> field + " is required.";
          case "INVALID_TYPE" -> "Attribute must be a string.";
          case "INVALID_VALUE" -> "Attribute violates the registration policy.";
          case "EMAIL_ALREADY_REGISTERED" -> "An account with this email already exists.";
          case "RESOURCE_TYPE_CONFLICT" -> "Resource type must be users.";
          case "CLIENT_ID_NOT_SUPPORTED" -> "Client-generated IDs are not supported.";
          case "MALFORMED_JSON" -> "Request must contain one valid JSON document.";
          case "INVALID_DOCUMENT" -> "Invalid registration document.";
          case "UNSUPPORTED_FIELD" -> "Request contains unsupported writable input.";
          case "UNSUPPORTED_MEDIA_TYPE" -> "Use application/vnd.api+json for the request.";
          case "NOT_ACCEPTABLE" -> "No acceptable JSON:API representation is available.";
          case "REQUEST_TOO_LARGE" -> "Registration document exceeds 65536 bytes.";
          case "METHOD_NOT_ALLOWED" -> "Use POST for registration.";
          default -> "Registration could not be completed.";
        };
    String title =
        status == 422
            ? "Invalid registration attributes"
            : status == 409
                ? "Registration conflict"
                : status >= 500 ? "Internal server error" : "Registration request rejected";
    JsonApiError item =
        JsonApiError.create()
            .withStatus(Integer.toString(status))
            .withCode(ErrorCode.valueOf(code).name())
            .withTitle(title)
            .withDetail(detail);
    if (pointer != null) {
      item = item.withSourcePointer(pointer);
    }
    if (field != null) {
      item = item.withMeta(Map.of("field", field));
    }
    return item;
  }
}
