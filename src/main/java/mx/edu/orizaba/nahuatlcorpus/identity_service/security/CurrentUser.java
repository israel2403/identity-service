package mx.edu.orizaba.nahuatlcorpus.identity_service.security;

import java.security.Principal;
import java.util.UUID;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

public record CurrentUser(UUID id, boolean admin) {
  public static CurrentUser from(Principal principal) {
    if (principal instanceof JwtAuthenticationToken token) {
      return new CurrentUser(
          UUID.fromString(token.getToken().getSubject()),
          token.getAuthorities().stream().anyMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN")));
    }
    return new CurrentUser(null, false);
  }
}
