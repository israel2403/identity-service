package mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi;

import java.util.List;

public final class JsonApiValidationFailure extends RuntimeException {
  private final List<JsonApiFailure> failures;

  public JsonApiValidationFailure(List<JsonApiFailure> failures) {
    super("Invalid attributes");
    this.failures = List.copyOf(failures);
  }

  public List<JsonApiFailure> failures() {
    return failures;
  }
}
