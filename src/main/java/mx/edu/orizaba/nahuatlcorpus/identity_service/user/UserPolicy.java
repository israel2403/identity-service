package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import java.util.UUID;

public final class UserPolicy {
  private UserPolicy() {}

  public static boolean canAssignAccess(boolean admin) {
    return admin;
  }

  public static boolean canRead(UUID actor, boolean admin, UUID target) {
    return admin || target.equals(actor);
  }

  public static boolean canUpdate(UUID actor, boolean admin, UUID target, String field) {
    boolean self = target.equals(actor);
    return switch (field) {
      case "fullname" -> self || admin;
      case "defaultVariant" -> self;
      case "roles", "status" -> admin;
      default -> false;
    };
  }
}
