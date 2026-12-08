package mx.edu.orizaba.nahuatlcorpus.identity_service.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jwt.SignedJWT;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.Role;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserService;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserStatus;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;

class TokenIssuerTest {
  @TempDir Path directory;
  private final DefaultResourceLoader resources = new DefaultResourceLoader();

  @Test
  void issuesP384TokensWithThumbprintsAndFifteenMinuteLifetime() throws Exception {
    var active = SigningKeyFixture.create(directory, "active");
    var previous = SigningKeyFixture.create(directory, "previous");
    var keys = new TokenSigningKeys(active.privateLocation(), previous.publicLocation(), resources);
    Instant now = Instant.parse("2026-12-08T12:00:00Z");
    var issuer = new TokenIssuer(keys, Clock.fixed(now, ZoneOffset.UTC));
    var user = userView();
    var access = issuer.issue(user, 7);
    var token = SignedJWT.parse(access.value());

    assertEquals(2, keys.publicKeys().getKeys().size());
    var key = (ECKey) keys.publicKeys().getKeyByKeyId(token.getHeader().getKeyID());
    assertFalse(key.isPrivate());
    assertEquals(key.computeThumbprint().toString(), key.getKeyID());
    assertEquals(JWSAlgorithm.ES384, token.getHeader().getAlgorithm());
    assertTrue(token.verify(new ECDSAVerifier(key)));
    var claims = token.getJWTClaimsSet();
    assertEquals("nahuatl-corpus", claims.getIssuer());
    assertEquals("nahuatl-corpus", claims.getAudience().getFirst());
    assertEquals(user.id().toString(), claims.getSubject());
    assertEquals(now, claims.getIssueTime().toInstant());
    assertEquals(now.plusSeconds(900), claims.getExpirationTime().toInstant());
    assertEquals(claims.getExpirationTime().toInstant(), access.expiresAt());
    assertEquals(7, claims.getIntegerClaim("ver"));
    assertEquals("Fixture user", claims.getStringClaim("name"));
    assertEquals("CONTRIBUTOR", claims.getStringListClaim("roles").getFirst());
    UUID.fromString(claims.getJWTID());
    assertNotEquals(claims.getJWTID(),
        SignedJWT.parse(issuer.issue(user, 7).value()).getJWTClaimsSet().getJWTID());
    assertFalse(access.toString().contains(access.value()));
  }

  @Test
  void resourceServerAcceptsBothLocalKeysDuringRotation() throws Exception {
    var previous = SigningKeyFixture.create(directory, "previous");
    var active = SigningKeyFixture.create(directory, "active");
    var oldKeys = new TokenSigningKeys(previous.privateLocation(), "", resources);
    var keys = new TokenSigningKeys(active.privateLocation(), previous.publicLocation(), resources);
    var account = userView();
    var users = mock(UserService.class);
    when(users.acceptsToken(account.id(), 1, account.roles())).thenReturn(true);
    var decoder = new JwtConfiguration().configuredJwtDecoder("", "", resources, users, keys);
    for (var signingKeys : new TokenSigningKeys[] {keys, oldKeys}) {
      var access = new TokenIssuer(signingKeys, Clock.systemUTC()).issue(account, 1);
      assertEquals(account.id().toString(), decoder.decode(access.value()).getSubject());
    }
  }

  @Test
  void refusesWrongCurveAndReportsUnconfiguredSigner() throws Exception {
    var wrong = SigningKeyFixture.create(directory, "wrong", "secp256r1");
    assertThrows(IllegalStateException.class,
        () -> new TokenSigningKeys(wrong.privateLocation(), "", resources));
    assertThrows(IllegalStateException.class,
        () -> new TokenSigningKeys("", wrong.publicLocation(), resources));
    var unsigned = new TokenIssuer(new TokenSigningKeys("", "", resources), Clock.systemUTC());
    assertEquals(ErrorCode.SERVICE_UNAVAILABLE,
        assertThrows(JsonApiFailure.class, () -> unsigned.issue(userView(), 0)).code());
  }

  private static UserView userView() {
    return new UserView(UUID.randomUUID(), "Fixture user", "fixture@example.invalid",
        Set.of(Role.CONTRIBUTOR), UserStatus.ACTIVE, null, Instant.EPOCH, 0);
  }
}
