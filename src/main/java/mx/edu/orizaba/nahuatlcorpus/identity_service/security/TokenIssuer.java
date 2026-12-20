package mx.edu.orizaba.nahuatlcorpus.identity_service.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jwt.JWTClaimsSet;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.Role;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserView;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class TokenIssuer {
  private static final Duration ACCESS_TTL = Duration.ofMinutes(15);
  private final TokenSigningKeys keys;
  private final Clock clock;

  public AccessToken issue(UserView account, int rolesVersion) {
    if (!keys.available()) {
      throw new JsonApiFailure(ErrorCode.SERVICE_UNAVAILABLE);
    }
    Instant issued = clock.instant().truncatedTo(ChronoUnit.SECONDS);
    Instant expires = issued.plus(ACCESS_TTL);
    var claims = new JWTClaimsSet.Builder()
        .issuer(JwtConfiguration.ISSUER)
        .audience(JwtConfiguration.ISSUER)
        .subject(account.id().toString())
        .issueTime(Date.from(issued))
        .expirationTime(Date.from(expires))
        .jwtID(UUID.randomUUID().toString())
        .claim("roles", account.roles().stream().sorted().map(Role::name).toList())
        .claim("name", account.fullname())
        .claim("ver", rolesVersion)
        .build();
    try {
      return new AccessToken(keys.sign(new JWSHeader.Builder(JWSAlgorithm.ES384)
          .type(JOSEObjectType.JWT), claims), expires);
    } catch (JOSEException failure) {
      throw new JsonApiFailure(ErrorCode.SERVICE_UNAVAILABLE);
    }
  }

  /** Audience only recording-service's upload endpoint accepts; every other service rejects it. */
  public static final String UPLOAD_AUDIENCE = "nahuatl-corpus-uploads";

  /**
   * A token that only lets a freed phone send recordings it made before [recordedBefore]. No roles,
   * and an audience of its own, so no other API accepts it.
   */
  public AccessToken issueUpload(UUID user, String name, UUID deviceUid, Instant recordedBefore) {
    if (!keys.available()) {
      throw new JsonApiFailure(ErrorCode.SERVICE_UNAVAILABLE);
    }
    Instant issued = clock.instant().truncatedTo(ChronoUnit.SECONDS);
    Instant expires = issued.plus(ACCESS_TTL);
    var claims = new JWTClaimsSet.Builder()
        .issuer(JwtConfiguration.ISSUER)
        .audience(UPLOAD_AUDIENCE)
        .subject(user.toString())
        .issueTime(Date.from(issued))
        .expirationTime(Date.from(expires))
        .jwtID(UUID.randomUUID().toString())
        .claim("name", name)
        .claim("device", deviceUid.toString())
        .claim("recorded_before", recordedBefore.getEpochSecond())
        .build();
    try {
      return new AccessToken(keys.sign(new JWSHeader.Builder(JWSAlgorithm.ES384)
          .type(JOSEObjectType.JWT), claims), expires);
    } catch (JOSEException failure) {
      throw new JsonApiFailure(ErrorCode.SERVICE_UNAVAILABLE);
    }
  }

  public record AccessToken(String value, Instant expiresAt) {
    @Override
    public String toString() {
      return "AccessToken[redacted]";
    }
  }
}
