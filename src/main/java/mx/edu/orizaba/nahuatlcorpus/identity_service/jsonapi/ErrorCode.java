package mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi;

public enum ErrorCode {
  MALFORMED_JSON(400, "Malformed json"),
  INVALID_DOCUMENT(400, "Invalid document"),
  INVALID_TYPE(400, "Invalid type"),
  UNSUPPORTED_FIELD(400, "Unsupported field"),
  UNSUPPORTED_QUERY_PARAMETER(400, "Unsupported query parameter"),
  DIGEST_REQUIRED(400, "Digest required"),
  RESOURCE_TYPE_CONFLICT(409, "Resource type conflict"),
  EMAIL_ALREADY_REGISTERED(409, "Email already registered"),
  RESOURCE_ALREADY_EXISTS(409, "Resource already exists"),
  VERSION_CONFLICT(409, "Version conflict"),
  INVALID_STATE_TRANSITION(409, "Invalid state transition"),
  DEVICE_IN_USE(409, "Device in use"),
  UNSUPPORTED_MEDIA_TYPE(415, "Unsupported media type"),
  NOT_ACCEPTABLE(406, "Not acceptable"),
  METHOD_NOT_ALLOWED(405, "Method not allowed"),
  REQUEST_TOO_LARGE(413, "Request too large"),
  REQUIRED_FIELD(422, "Required field"),
  INVALID_VALUE(422, "Invalid value"),
  DUPLICATE_EXPRESSION(422, "Expression already recorded"),
  UNKNOWN_CATEGORY(422, "Unknown category"),
  UNKNOWN_VARIANT(422, "Unknown variant"),
  TAKES_INCOMPLETE(422, "Takes incomplete"),
  DUPLICATE_TAKE(422, "Duplicate take"),
  DIGEST_MISMATCH(422, "Digest mismatch"),
  AUDIO_FORMAT_UNSUPPORTED(422, "Audio format unsupported"),
  AUDIO_TOO_SHORT(422, "Audio too short"),
  AUDIO_TOO_LONG(422, "Audio too long"),
  AUDIO_SILENT(422, "Audio silent"),
  AUDIO_CORRUPT(422, "Audio corrupt"),
  AUTHENTICATION_REQUIRED(401, "Authentication required"),
  INVALID_CREDENTIALS(401, "Invalid credentials"),
  INVALID_REFRESH_TOKEN(401, "Invalid refresh token"),
  ACCOUNT_DISABLED(403, "Account disabled"),
  INSUFFICIENT_ROLE(403, "Insufficient role"),
  UPLOAD_PERIOD_ENDED(403, "Upload period ended"),
  ROLE_ASSIGNMENT_FORBIDDEN(403, "Role assignment forbidden"),
  CLIENT_ID_NOT_SUPPORTED(403, "Client id not supported"),
  RESOURCE_NOT_FOUND(404, "Resource not found"),
  APP_UPDATE_REQUIRED(426, "App update required"),
  TOO_MANY_REQUESTS(429, "Too many requests"),
  TOO_MANY_LOGIN_ATTEMPTS(429, "Too many login attempts"),
  SERVICE_UNAVAILABLE(503, "Service unavailable"),
  INTERNAL_ERROR(500, "Internal server error");

  private final int status;
  private final String title;

  ErrorCode(int status, String title) {
    this.status = status;
    this.title = title;
  }

  public int status() {
    return status;
  }

  public String title() {
    return title;
  }
}
