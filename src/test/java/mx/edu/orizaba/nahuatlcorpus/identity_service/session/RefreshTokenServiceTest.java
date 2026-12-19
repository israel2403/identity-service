package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.device.DevicePolicy;
import mx.edu.orizaba.nahuatlcorpus.identity_service.device.DeviceStore;
import mx.edu.orizaba.nahuatlcorpus.identity_service.security.TokenIssuer;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.Role;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccount;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountRepository;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class RefreshTokenServiceTest {
  private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");
  private final RefreshTokenStore store = mock(RefreshTokenStore.class);
  private final UserAccountRepository accounts = mock(UserAccountRepository.class);
  private final TokenIssuer issuer = mock(TokenIssuer.class);
  private final UserAccount account = mock(UserAccount.class);
  private final UUID owner = UUID.randomUUID();
  private final UUID family = UUID.randomUUID();
  private final UUID id = UUID.randomUUID();
  private final RefreshToken token = RefreshToken.generate();
  private final DeviceStore devices = mock(DeviceStore.class);
  private final RefreshTokenService service = new RefreshTokenService(
      store, accounts, issuer, Clock.fixed(NOW, ZoneOffset.UTC), devices, new DevicePolicy(false));

  @BeforeEach
  void account() {
    when(store.owner(any(byte[].class))).thenReturn(Optional.of(owner));
    when(accounts.lockById(owner)).thenReturn(Optional.of(account));
    when(account.getId()).thenReturn(owner);
    when(account.getRolesVersion()).thenReturn(2);
    when(account.getStatus()).thenReturn(UserStatus.ACTIVE);
    when(account.getRoles()).thenReturn(Set.of(Role.CONTRIBUTOR));
    when(issuer.issue(any(), eq(2))).thenReturn(new TokenIssuer.AccessToken("synthetic-token", NOW.plusSeconds(900)));
  }

  @Test
  void rotatesUnderAccountLockAndPersistsOnlyTheSuccessorDigest() throws Exception {
    when(store.find(any(byte[].class))).thenReturn(Optional.of(
        new RefreshTokenStore.StoredToken(id, family, 2, NOW.plusSeconds(1), false, null)));
    var result = service.rotate(token.value()).orElseThrow();
    assertEquals(family, result.family());
    assertNotEquals(token, result.refresh());
    assertEquals(NOW.plusSeconds(30 * 24 * 60 * 60), result.refreshExpires());
    assertEquals(32, Base64.getUrlDecoder().decode(result.refresh().value()).length);
    byte[] expected = MessageDigest.getInstance("SHA-256")
        .digest(result.refresh().value().getBytes(StandardCharsets.US_ASCII));
    var order = inOrder(accounts, store);
    order.verify(store).owner(eq(token.hash()));
    order.verify(accounts).lockById(owner);
    order.verify(store).find(eq(token.hash()));
    var successor = ArgumentCaptor.forClass(UUID.class);
    var digest = ArgumentCaptor.forClass(byte[].class);
    order.verify(store).insert(successor.capture(), eq(family), eq(owner), eq(2),
        digest.capture(), eq(NOW), eq(result.refreshExpires()), isNull());
    assertArrayEquals(expected, digest.getValue());
    order.verify(store).replace(id, successor.getValue(), NOW);
  }

  @Test
  void revokedTokenReplayRevokesFamilyWithoutIssuingAnything() {
    when(store.find(any(byte[].class))).thenReturn(Optional.of(
        new RefreshTokenStore.StoredToken(id, family, 2, NOW.plusSeconds(1), true, null)));
    assertTrue(service.rotate(token.value()).isEmpty());
    verify(store).revokeFamily(family, NOW);
    verifyNoInteractions(issuer);
  }

  @Test
  void rejectsExpiredStaleAndDisabledTokens() {
    when(store.find(any(byte[].class))).thenReturn(
        Optional.of(new RefreshTokenStore.StoredToken(id, family, 2, NOW, false, null)),
        Optional.of(new RefreshTokenStore.StoredToken(id, family, 1, NOW.plusSeconds(1), false, null)),
        Optional.of(new RefreshTokenStore.StoredToken(id, family, 2, NOW.plusSeconds(1), false, null)));
    assertTrue(service.rotate(token.value()).isEmpty());
    assertTrue(service.rotate(token.value()).isEmpty());
    when(account.getStatus()).thenReturn(UserStatus.DISABLED);
    assertTrue(service.rotate(token.value()).isEmpty());
    verifyNoInteractions(issuer);
    verify(store, never()).revokeFamily(any(), any());
  }

  @Test
  void logoutOnlyRevokesTheOwnersFamilyEvenWhenTokenWasAlreadyRotated() {
    when(store.find(any(byte[].class))).thenReturn(Optional.of(
        new RefreshTokenStore.StoredToken(id, family, 2, NOW.plusSeconds(1), true, null)));
    service.logout(UUID.randomUUID(), token.value());
    verify(store, never()).revokeFamily(any(), any());
    service.logout(owner, token.value());
    verify(store).revokeFamily(family, NOW);
  }

  @Test
  void canonicalTokensDoNotExposeTheirValueInDiagnostics() {
    assertEquals(token, RefreshToken.parse(token.value()).orElseThrow());
    assertFalse(token.toString().contains(token.value()));
    assertTrue(RefreshToken.parse("not-a-token").isEmpty());
    assertTrue(RefreshToken.parse("A".repeat(42) + "B").isEmpty());
  }
}
