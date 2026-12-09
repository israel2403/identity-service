package mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi;

public final class JsonApiFailure extends RuntimeException {
  private final ErrorCode code;
  private final String sourceMember;
  private final String sourceValue;
  private final Long retryAfter;

  public JsonApiFailure(ErrorCode code) {
    this(code, null, null, null);
  }

  private JsonApiFailure(ErrorCode code, String sourceMember, String sourceValue, Long retryAfter) {
    super(code.title());
    this.code = code;
    this.sourceMember = sourceMember;
    this.sourceValue = sourceValue;
    this.retryAfter = retryAfter;
  }

  public static JsonApiFailure pointer(ErrorCode code, String pointer) {
    return new JsonApiFailure(code, "pointer", pointer, null);
  }

  public static JsonApiFailure parameter(ErrorCode code, String parameter) {
    return new JsonApiFailure(code, "parameter", parameter, null);
  }

  public static JsonApiFailure header(ErrorCode code, String header) {
    return new JsonApiFailure(code, "header", header, null);
  }

  public static JsonApiFailure retryLater(ErrorCode code, long seconds) {
    return new JsonApiFailure(code, null, null, seconds);
  }

  public Long retryAfter() {
    return retryAfter;
  }

  public ErrorCode code() {
    return code;
  }

  public String sourceMember() {
    return sourceMember;
  }

  public String sourceValue() {
    return sourceValue;
  }
}
