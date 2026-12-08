package mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi;

public final class JsonApiFailure extends RuntimeException {
  private final ErrorCode code;
  private final String sourceMember;
  private final String sourceValue;

  public JsonApiFailure(ErrorCode code) {
    this(code, null, null);
  }

  private JsonApiFailure(ErrorCode code, String sourceMember, String sourceValue) {
    super(code.title());
    this.code = code;
    this.sourceMember = sourceMember;
    this.sourceValue = sourceValue;
  }

  public static JsonApiFailure pointer(ErrorCode code, String pointer) {
    return new JsonApiFailure(code, "pointer", pointer);
  }

  public static JsonApiFailure parameter(ErrorCode code, String parameter) {
    return new JsonApiFailure(code, "parameter", parameter);
  }

  public static JsonApiFailure header(ErrorCode code, String header) {
    return new JsonApiFailure(code, "header", header);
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
