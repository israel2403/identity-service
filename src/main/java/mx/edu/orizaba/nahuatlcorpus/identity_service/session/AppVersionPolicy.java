package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import java.util.Map;
import java.util.regex.Pattern;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class AppVersionPolicy {
  private static final Pattern VERSION_CODE = Pattern.compile("[0-9]{1,9}");

  private final int minVersionCode;

  AppVersionPolicy(@Value("${identity.app.min-version-code:0}") int minVersionCode) {
    this.minVersionCode = minVersionCode;
  }

  /** Only enforce the minimum for clients reporting a valid Android version code. */
  void check(String header) {
    if (minVersionCode <= 0 || header == null || !VERSION_CODE.matcher(header).matches()) {
      return;
    }
    int versionCode = Integer.parseInt(header);
    if (versionCode > 0 && versionCode < minVersionCode) {
      throw JsonApiFailure.withMeta(ErrorCode.APP_UPDATE_REQUIRED, Map.of("minVersionCode", minVersionCode));
    }
  }
}
