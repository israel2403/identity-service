package mx.edu.orizaba.nahuatlcorpus.identity_service.device;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * [required]: logins must name a device and sessions without one can no longer be refreshed. Off
 * until every phone runs an app version that sends its device; until then device-bound logins
 * already follow the one-phone rule and older sessions are left alone.
 */
@Component
public class DevicePolicy {
  /** How far a phone's clock may be from the server's when it signs a login. */
  public static final Duration CLOCK_TOLERANCE = Duration.ofMinutes(10);

  private final boolean required;

  public DevicePolicy(@Value("${identity.devices.required:false}") boolean required) {
    this.required = required;
  }

  public boolean required() {
    return required;
  }
}
