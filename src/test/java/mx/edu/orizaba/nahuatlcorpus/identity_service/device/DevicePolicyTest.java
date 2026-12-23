package mx.edu.orizaba.nahuatlcorpus.identity_service.device;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.Role;
import org.junit.jupiter.api.Test;

class DevicePolicyTest {
  @Test
  void phoneRolesNeedAPhoneAndOthersDoNot() {
    var policy = new DevicePolicy(false, " CONTRIBUTOR , SPECIALIST ");

    assertTrue(policy.requiredFor(Set.of(Role.CONTRIBUTOR)));
    assertTrue(policy.requiredFor(Set.of(Role.SPECIALIST)));
    assertTrue(policy.requiredFor(Set.of(Role.ADMIN, Role.SPECIALIST)));
    assertFalse(policy.requiredFor(Set.of(Role.ADMIN)));
    assertFalse(policy.requiredFor(Set.of()));
    assertFalse(policy.required());
  }

  @Test
  void requiredAppliesToEveryAccount() {
    var policy = new DevicePolicy(true, "");

    assertTrue(policy.required());
    assertTrue(policy.requiredFor(Set.of(Role.ADMIN)));
    assertTrue(policy.requiredFor(Set.of()));
  }

  @Test
  void noPhoneRolesByDefaultInTheOneArgumentConstructor() {
    assertFalse(new DevicePolicy(false).requiredFor(Set.of(Role.CONTRIBUTOR)));
  }

  @Test
  void anUnknownRoleStopsStartup() {
    assertThrows(IllegalArgumentException.class, () -> new DevicePolicy(false, "CONTRIBUTOR,TEACHER"));
  }
}
