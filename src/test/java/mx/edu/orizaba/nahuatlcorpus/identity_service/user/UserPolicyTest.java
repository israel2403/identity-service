package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UserPolicyTest {
  @Test
  void checksEveryWritableFieldAgainstActorPolicy() {
    var self = UUID.randomUUID();
    var admin = UUID.randomUUID();
    for (String field : Set.of("fullname", "email", "password", "defaultVariant", "roles", "status")) {
      assertFalse(UserPolicy.canUpdate(null, false, self, field), field);
      assertEquals(Set.of("fullname", "defaultVariant").contains(field),
          UserPolicy.canUpdate(self, false, self, field), field);
      assertEquals(Set.of("fullname", "roles", "status").contains(field),
          UserPolicy.canUpdate(admin, true, self, field), field);
    }
    assertTrue(UserPolicy.canUpdate(admin, true, admin, "defaultVariant"));
    assertFalse(UserPolicy.canAssignAccess(false));
    assertTrue(UserPolicy.canAssignAccess(true));
    assertTrue(UserPolicy.canRead(self, false, self));
    assertTrue(UserPolicy.canRead(admin, true, self));
    assertFalse(UserPolicy.canRead(admin, false, self));
    assertFalse(UserPolicy.canRead(null, false, self));
  }

  @Test
  void incrementsRolesVersionOnlyWhenAuthorizationChanges() {
    var account = new UserAccount("Fixture", "fixture@example.invalid", "encoded-placeholder");
    assertEquals(0, account.getRolesVersion());
    account.update("New name", "example", account.getRoles(), account.getStatus());
    assertEquals(0, account.getRolesVersion());
    account.update("New name", "example", Set.of(Role.ADMIN), UserStatus.ACTIVE);
    assertEquals(1, account.getRolesVersion());
    account.update("New name", "example", Set.of(Role.ADMIN), UserStatus.DISABLED);
    assertEquals(2, account.getRolesVersion());
    account.update("New name", "example", Set.of(Role.ADMIN), UserStatus.DISABLED);
    assertEquals(2, account.getRolesVersion());
    account.update("New name", null, Set.of(Role.CONTRIBUTOR), UserStatus.ACTIVE);
    assertEquals(3, account.getRolesVersion());
  }
}
