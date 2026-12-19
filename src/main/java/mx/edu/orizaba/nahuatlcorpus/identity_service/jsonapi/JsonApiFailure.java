package mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi;

import java.util.Map;

public final class JsonApiFailure extends RuntimeException {
  private final ErrorCode code;
  private final String sourceMember;
  private final String sourceValue;
  private final Long retryAfter;
  private final Map<String, Object> meta;

  public JsonApiFailure(ErrorCode code) {
    this(code, null, null, null, null);
  }

  private JsonApiFailure(ErrorCode code, String sourceMember, String sourceValue, Long retryAfter,
      Map<String, Object> meta) {
    super(code.title());
    this.code = code;
    this.sourceMember = sourceMember;
    this.sourceValue = sourceValue;
    this.retryAfter = retryAfter;
    this.meta = meta == null ? null : Map.copyOf(meta);
  }

  /** An error whose JSON:API {@code meta} tells the client what to show, e.g. which phone holds the account. */
  public static JsonApiFailure withMeta(ErrorCode code, Map<String, Object> meta) {
    return new JsonApiFailure(code, null, null, null, meta);
  }

  public static JsonApiFailure pointer(ErrorCode code, String pointer) {
    return new JsonApiFailure(code, "pointer", pointer, null, null);
  }

  public static JsonApiFailure parameter(ErrorCode code, String parameter) {
    return new JsonApiFailure(code, "parameter", parameter, null, null);
  }

  public static JsonApiFailure header(ErrorCode code, String header) {
    return new JsonApiFailure(code, "header", header, null, null);
  }

  public static JsonApiFailure retryLater(ErrorCode code, long seconds) {
    return new JsonApiFailure(code, null, null, seconds, null);
  }

  public Map<String, Object> meta() {
    return meta;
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
