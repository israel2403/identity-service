package mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Handles container error dispatches, including errors before MVC selects a controller. */
@RestController
@RequiredArgsConstructor
public class JsonApiErrorController implements ErrorController {
  private final JsonApiExceptionHandler errors;

  @RequestMapping("${server.error.path:/error}")
  public ResponseEntity<String> error(HttpServletRequest request) {
    Object status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
    ErrorCode code = switch (status instanceof Integer value ? value : 500) {
      case 400 -> ErrorCode.INVALID_DOCUMENT;
      case 401 -> ErrorCode.AUTHENTICATION_REQUIRED;
      case 403 -> ErrorCode.INSUFFICIENT_ROLE;
      case 404 -> ErrorCode.RESOURCE_NOT_FOUND;
      case 405 -> ErrorCode.METHOD_NOT_ALLOWED;
      case 406 -> ErrorCode.NOT_ACCEPTABLE;
      case 413 -> ErrorCode.REQUEST_TOO_LARGE;
      case 415 -> ErrorCode.UNSUPPORTED_MEDIA_TYPE;
      default -> ErrorCode.INTERNAL_ERROR;
    };
    return errors.apiFailure(new JsonApiFailure(code));
  }
}
