package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.events.UserEventType;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.events.UserEvents;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.events.UserSnapshot;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiValidationFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.security.CurrentUser;
import mx.edu.orizaba.nahuatlcorpus.identity_service.session.RefreshTokenStore;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

@Service
@RequiredArgsConstructor
public class UserService {
  private static final Set<String> EDITABLE = Set.of("fullname", "defaultVariant", "roles", "status");

  private final UserAccountRepository accounts;
  private final RefreshTokenStore refreshTokens;
  private final Clock clock;
  private final UserEvents events;

  @Transactional(readOnly = true)
  public boolean acceptsToken(UUID id, long version, Set<Role> roles) {
    return accounts.findById(id)
        .filter(account -> account.getStatus() == UserStatus.ACTIVE)
        .filter(account -> version >= account.getRolesVersion())
        .filter(account -> account.getRoles().containsAll(roles))
        .isPresent();
  }

  @Transactional(readOnly = true)
  public UserView get(CurrentUser actor, UUID id) {
    return UserView.from(readable(actor, id));
  }

  @Transactional(readOnly = true)
  UserPage list(UserPageRequest request) {
    Specification<UserAccount> filter = (root, query, builder) -> {
      var predicates = new ArrayList<Predicate>();
      if (request.email() != null) {
        predicates.add(builder.equal(root.get("email"), request.email()));
      }
      if (request.role() != null) {
        predicates.add(builder.isMember(request.role(), root.<Set<Role>>get("roles")));
      }
      if (request.after() != null) {
        predicates.add(builder.greaterThan(root.<UUID>get("id"), request.after()));
      }
      return builder.and(predicates.toArray(Predicate[]::new));
    };
    var rows = accounts.findAll(filter, PageRequest.of(0, request.size() + 1, Sort.by("id")))
        .getContent();
    List<UserView> results = rows.stream().limit(request.size()).map(UserView::from).toList();
    String next = rows.size() > request.size() ? request.next(results.getLast().id()) : null;
    return new UserPage(results, next);
  }

  @Transactional
  public UserView update(CurrentUser actor, UUID id, int expectedVersion, JsonNode attributes) {
    requireReadable(actor, id);
    var user = accounts.lockById(id).orElseThrow(() -> new JsonApiFailure(ErrorCode.RESOURCE_NOT_FOUND));
    for (String field : attributes.propertyNames()) {
      if (!EDITABLE.contains(field)) {
        throw JsonApiFailure.pointer(ErrorCode.UNSUPPORTED_FIELD, "/data/attributes");
      }
      if (!UserPolicy.canUpdate(actor.id(), actor.admin(), id, field)) {
        throw JsonApiFailure.pointer(ErrorCode.INSUFFICIENT_ROLE, "/data/attributes/" + field);
      }
    }
    if (expectedVersion != user.getVersion()) {
      throw versionConflict();
    }

    String fullname = user.getFullname();
    String variant = user.getDefaultVariant();
    Set<Role> roles = user.getRoles();
    UserStatus status = user.getStatus();
    var violations = new ArrayList<JsonApiFailure>();
    for (String field : attributes.propertyNames()) {
      try {
        var value = attributes.get(field);
        switch (field) {
          case "fullname" -> fullname = UserFields.fullname(value);
          case "defaultVariant" -> variant = UserFields.variant(value);
          case "roles" -> roles = UserFields.roles(value);
          case "status" -> status = UserFields.status(value);
          default -> throw new IllegalStateException("Unknown editable field");
        }
      } catch (JsonApiFailure failure) {
        violations.add(failure);
      }
    }
    if (!violations.isEmpty()) {
      throw new JsonApiValidationFailure(violations);
    }
    var before = UserSnapshot.from(user);
    int previousRolesVersion = user.getRolesVersion();
    user.update(fullname, variant, roles, status);
    try {
      accounts.flush();
    } catch (OptimisticLockingFailureException failure) {
      throw versionConflict();
    }
    if (user.getRolesVersion() != previousRolesVersion) {
      refreshTokens.revokeUser(id, clock.instant());
    }
    var snapshot = UserSnapshot.from(user);
    if (!snapshot.equals(before)) {
      events.append(UserEventType.UPDATED, snapshot);
    }
    return UserView.from(user);
  }

  private UserAccount readable(CurrentUser actor, UUID id) {
    requireReadable(actor, id);
    return accounts.findById(id).orElseThrow(() -> new JsonApiFailure(ErrorCode.RESOURCE_NOT_FOUND));
  }

  private static void requireReadable(CurrentUser actor, UUID id) {
    if (!UserPolicy.canRead(actor.id(), actor.admin(), id)) {
      throw new JsonApiFailure(ErrorCode.RESOURCE_NOT_FOUND);
    }
  }

  private static JsonApiFailure versionConflict() {
    return JsonApiFailure.pointer(ErrorCode.VERSION_CONFLICT, "/data/meta/version");
  }

  record UserPage(List<UserView> users, String next) {}
}
