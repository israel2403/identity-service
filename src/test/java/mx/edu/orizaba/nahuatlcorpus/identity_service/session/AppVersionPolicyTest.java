package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Map;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class AppVersionPolicyTest {
  private final AppVersionPolicy policy = new AppVersionPolicy(10);

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" ", "garbage", "-1", "+1", "0", "000", "1.0", " 1", "1 ", "0000000001",
      "9999999999", "９"})
  void ignoresMissingOrInvalidVersions(String header) {
    policy.check(header);
  }

  @ParameterizedTest
  @ValueSource(strings = {"1", "9", "000000009"})
  void rejectsOlderVersionsWithTheMinimum(String header) {
    var failure = assertThrows(JsonApiFailure.class, () -> policy.check(header));
    assertEquals(ErrorCode.APP_UPDATE_REQUIRED, failure.code());
    assertEquals(Map.of("minVersionCode", 10), failure.meta());
  }

  @ParameterizedTest
  @ValueSource(strings = {"10", "11", "999999999"})
  void acceptsSupportedVersions(String header) {
    policy.check(header);
  }

  @Test
  void zeroDisablesTheGate() {
    new AppVersionPolicy(0).check("1");
  }
}
