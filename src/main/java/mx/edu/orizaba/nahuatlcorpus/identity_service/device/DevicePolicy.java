package mx.edu.orizaba.nahuatlcorpus.identity_service.device;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.Role;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Which sessions must belong to a registered phone.
 *
 * <p>[phoneRoles]: accounts holding any of these roles work only from the phone app, so their
 * logins must name a device and their sessions without one can no longer be refreshed. Other
 * accounts (the admin console, service accounts) sign in with email and password only.
 *
 * <p>[required]: the same rule for every account.
 */
@Component
public class DevicePolicy {
  /** How far a phone's clock may be from the server's when it signs a login. */
  public static final Duration CLOCK_TOLERANCE = Duration.ofMinutes(10);

  private final boolean required;
  private final Set<Role> phoneRoles;

  @Autowired
  public DevicePolicy(
      @Value("${identity.devices.required:false}") boolean required,
      @Value("${identity.devices.required-roles:CONTRIBUTOR,SPECIALIST}") String phoneRoles) {
    this.required = required;
    this.phoneRoles = roles(phoneRoles);
  }

  public DevicePolicy(boolean required) {
    this(required, "");
  }

  /** Every login must name a phone, whatever the account. */
  public boolean required() {
    return required;
  }

  /** Whether an account with these roles must use a registered phone. */
  public boolean requiredFor(Collection<Role> roles) {
    return required || roles.stream().anyMatch(phoneRoles::contains);
  }

  private static Set<Role> roles(String value) {
    var roles = EnumSet.noneOf(Role.class);
    Arrays.stream(value.split(","))
        .map(String::strip)
        .filter(name -> !name.isEmpty())
        .forEach(name -> roles.add(Role.valueOf(name)));
    return roles;
  }
}
