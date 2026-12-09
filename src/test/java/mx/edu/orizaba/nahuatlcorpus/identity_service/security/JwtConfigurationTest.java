package mx.edu.orizaba.nahuatlcorpus.identity_service.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.Role;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.security.oauth2.jwt.JwtException;

class JwtConfigurationTest {
  @Test
  void verifiesSignatureIssuerAudienceExpiryAndAccount() {
    var testKey = new TestJwt();
    var user = UUID.randomUUID();
    var roles = Set.of(Role.CONTRIBUTOR);
    var users = mock(UserService.class);
    when(users.acceptsToken(user, 2, roles)).thenReturn(true);
    var decoder = new JwtConfiguration().jwtDecoder("", testKey.publicKeyLocation(),
        new DefaultResourceLoader(), users);

    var valid = decoder.decode(testKey.sign(user, 2, Role.CONTRIBUTOR));
    assertEquals(user.toString(), valid.getSubject());
    assertEquals(roles, JwtConfiguration.roles(valid));
    Instant future = Instant.now().plusSeconds(300);
    for (String token : new String[] {
        new TestJwt().sign(user, 2, Role.CONTRIBUTOR),
        testKey.sign(user, 2, roles, "another-issuer", "nahuatl-corpus", future),
        testKey.sign(user, 2, roles, "nahuatl-corpus", "another-audience", future),
        testKey.sign(user, 2, roles, "nahuatl-corpus", "nahuatl-corpus", Instant.now().minusSeconds(600)),
        testKey.sign(user, 1, Role.CONTRIBUTOR),
        testKey.sign(user, 2, Role.ADMIN)
    }) {
      assertThrows(JwtException.class, () -> decoder.decode(token));
    }
  }

  @Test
  void failsClosedWithoutVerificationConfiguration() {
    var config = new JwtConfiguration();
    var loader = new DefaultResourceLoader();
    var users = mock(UserService.class);
    assertThrows(JwtException.class, () -> config.jwtDecoder("", "", loader, users).decode("synthetic"));
    assertThrows(IllegalStateException.class, () -> config.jwtDecoder("https://example.invalid/jwks", "key", loader, users));
  }
}
