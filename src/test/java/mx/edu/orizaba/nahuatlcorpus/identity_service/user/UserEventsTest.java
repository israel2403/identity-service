package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.security.CurrentUser;
import mx.edu.orizaba.nahuatlcorpus.identity_service.session.RefreshTokenStore;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.events.UserEventType;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.events.UserEvents;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.events.UserSnapshot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

class UserEventsTest {
  private final UserAccountRepository accounts = mock(UserAccountRepository.class);
  private final UserEvents events = mock(UserEvents.class);
  private final UserAccountWriter writer = new UserAccountWriter(accounts, events);
  private final UserService users =
      new UserService(accounts, mock(RefreshTokenStore.class), Clock.systemUTC(), events);
  private final JsonMapper json = JsonMapper.builder().build();

  @ParameterizedTest
  @CsvSource({"false,CONTRIBUTOR,ACTIVE", "true,ADMIN,DISABLED"})
  void registrationEmitsAFullSafeSnapshot(boolean privileged, String role, String status) {
    UUID id = UUID.randomUUID();
    when(accounts.saveAndFlush(any(UserAccount.class))).thenAnswer(call -> {
      UserAccount account = call.getArgument(0);
      ReflectionTestUtils.setField(account, "id", id);
      return account;
    });
    if (privileged) {
      writer.create("Fixture user", "fixture@example.invalid", "synthetic-hash",
          Set.of(Role.valueOf(role)), UserStatus.valueOf(status));
    } else {
      writer.create("Fixture user", "fixture@example.invalid", "synthetic-hash");
    }

    var snapshot = ArgumentCaptor.forClass(UserSnapshot.class);
    verify(events).append(eq(UserEventType.REGISTERED), snapshot.capture());
    var payload = json.valueToTree(snapshot.getValue());
    assertEquals(Set.of("userId", "fullName", "roles", "status", "defaultVariant", "version",
        "createdAt", "updatedAt"), new HashSet<>(payload.propertyNames()));
    assertEquals(id.toString(), payload.path("userId").stringValue());
    assertEquals(List.of(role), snapshot.getValue().roles());
    assertEquals(status, payload.path("status").stringValue());
    assertFalse(payload.toString().contains("fixture@example.invalid"));
    assertFalse(payload.toString().contains("synthetic-hash"));
  }

  @ParameterizedTest
  @CsvSource({
    "false,fullname,\"Renamed\",fullName",
    "false,defaultVariant,\"zongolica-ver\",defaultVariant",
    "true,roles,[\"SPECIALIST\"],roles",
    "true,status,\"DISABLED\",status"
  })
  void editableWritesEmitUpdatedSnapshots(
      boolean admin, String field, String value, String snapshotField) {
    var account = existingAccount();
    when(accounts.lockById(account.getId())).thenReturn(Optional.of(account));
    var actor = new CurrentUser(admin ? UUID.randomUUID() : account.getId(), admin);
    users.update(actor, account.getId(), 0, json.readTree("{\"" + field + "\":" + value + "}"));

    var snapshot = ArgumentCaptor.forClass(UserSnapshot.class);
    verify(events).append(eq(UserEventType.UPDATED), snapshot.capture());
    assertEquals(json.readTree(value), json.valueToTree(snapshot.getValue()).path(snapshotField));
  }

  @Test
  void duplicateRegistrationAndRejectedUpdatesDoNotEmit() {
    when(accounts.saveAndFlush(any(UserAccount.class))).thenThrow(new DataIntegrityViolationException("Fixture"));
    assertThrows(DataIntegrityViolationException.class,
        () -> writer.create("Fixture user", "fixture@example.invalid", "synthetic-hash"));

    var account = existingAccount();
    when(accounts.lockById(account.getId())).thenReturn(Optional.of(account));
    var self = new CurrentUser(account.getId(), false);
    assertThrows(JsonApiFailure.class, () -> users.update(
        self, account.getId(), 1, json.readTree("{\"fullname\":\"Stale\"}")));
    assertThrows(JsonApiFailure.class, () -> users.update(
        self, account.getId(), 0, json.readTree("{\"roles\":[\"ADMIN\"]}")));
    verifyNoInteractions(events);
  }

  private static UserAccount existingAccount() {
    var account = new UserAccount("Fixture user", "fixture@example.invalid", "synthetic-hash");
    ReflectionTestUtils.setField(account, "id", UUID.randomUUID());
    return account;
  }
}
