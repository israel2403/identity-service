package mx.edu.orizaba.nahuatlcorpus.identity_service.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.Role;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ResourceLoader;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class JwtConfiguration {
  static final String ISSUER = "nahuatl-corpus";

  @Bean
  JwtDecoder configuredJwtDecoder(
      @Value("${identity.jwt.jwk-set-uri:}") String jwkSetUri,
      @Value("${identity.jwt.public-key-location:}") String publicKeyLocation,
      ResourceLoader resources,
      UserService users,
      TokenSigningKeys keys) {
    if (!keys.available()) {
      return jwtDecoder(jwkSetUri, publicKeyLocation, resources, users);
    }
    if (!jwkSetUri.isBlank() || !publicKeyLocation.isBlank()) {
      throw new IllegalStateException("Configure exactly one JWT key source");
    }
    return validateWith(decoder(keys.publicKeys(), JWSAlgorithm.ES384), users);
  }

  JwtDecoder jwtDecoder(
      String jwkSetUri, String publicKeyLocation, ResourceLoader resources, UserService users) {
    if (!jwkSetUri.isBlank() && !publicKeyLocation.isBlank()) {
      throw new IllegalStateException("Configure exactly one JWT key source");
    }
    if (jwkSetUri.isBlank() && publicKeyLocation.isBlank()) {
      // Public registration can run before the operator configures token verification.
      return token -> {
        throw new BadJwtException("JWT verification is unavailable");
      };
    }

    NimbusJwtDecoder decoder =
        jwkSetUri.isBlank()
            ? localDecoder(resources, publicKeyLocation)
            : NimbusJwtDecoder.withJwkSetUri(jwkSetUri)
                .jwsAlgorithms(algorithms -> {
                  algorithms.clear();
                  algorithms.add(SignatureAlgorithm.ES384);
                })
                .build();
    return validateWith(decoder, users);
  }

  private static JwtDecoder validateWith(NimbusJwtDecoder decoder, UserService users) {
    var standard = JwtValidators.createDefaultWithIssuer(ISSUER);
    decoder.setJwtValidator(jwt -> {
      var result = standard.validate(jwt);
      return result.hasErrors() ? result : validateAccount(jwt, users);
    });
    return decoder;
  }

  private static NimbusJwtDecoder localDecoder(ResourceLoader resources, String location) {
    var resource = resources.getResource(location.startsWith("/") ? "file:" + location : location);
    try (var stream = resource.getInputStream()) {
      var pem = new String(stream.readAllBytes(), StandardCharsets.US_ASCII);
      var key = parseKey(pem);
      JWK jwk;
      JWSAlgorithm algorithm;
      if (key instanceof ECPublicKey ec) {
        jwk = new ECKey.Builder(Curve.P_384, ec).build();
        algorithm = JWSAlgorithm.ES384;
      } else if (key instanceof RSAPublicKey rsa && rsa.getModulus().bitLength() >= 2048) {
        jwk = new RSAKey.Builder(rsa).build();
        algorithm = JWSAlgorithm.RS256;
      } else {
        throw new IllegalArgumentException("Unsupported public key");
      }
      return decoder(new JWKSet(jwk), algorithm);
    } catch (IOException | GeneralSecurityException | IllegalArgumentException failure) {
      throw new IllegalStateException("Invalid JWT public key configuration");
    }
  }

  private static NimbusJwtDecoder decoder(JWKSet keys, JWSAlgorithm algorithm) {
    var processor = new DefaultJWTProcessor<SecurityContext>();
    processor.setJWSKeySelector(new JWSVerificationKeySelector<>(
        algorithm, new ImmutableJWKSet<>(keys)));
    return new NimbusJwtDecoder(processor);
  }

  private static PublicKey parseKey(String pem) throws GeneralSecurityException {
    String text = pem.strip();
    if (!text.startsWith("-----BEGIN PUBLIC KEY-----") || !text.endsWith("-----END PUBLIC KEY-----")) {
      throw new IllegalArgumentException("Expected a public-key PEM");
    }
    var encoded = new X509EncodedKeySpec(Base64.getDecoder().decode(
        text.replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replaceAll("\\s+", "")));
    try {
      return KeyFactory.getInstance("EC").generatePublic(encoded);
    } catch (GeneralSecurityException failure) {
      return KeyFactory.getInstance("RSA").generatePublic(encoded);
    }
  }

  private static OAuth2TokenValidatorResult validateAccount(Jwt jwt, UserService users) {
    Object version = jwt.getClaims().get("ver");
    Set<Role> roles = roles(jwt);
    if (jwt.getExpiresAt() == null || jwt.getAudience() == null || !jwt.getAudience().contains(ISSUER)
        || jwt.getSubject() == null || !(version instanceof Integer || version instanceof Long)
        || ((Number) version).longValue() < 0 || roles.isEmpty()) {
      return invalidToken();
    }
    UUID id;
    try {
      id = UUID.fromString(jwt.getSubject());
    } catch (IllegalArgumentException failure) {
      return invalidToken();
    }
    return id.toString().equalsIgnoreCase(jwt.getSubject())
            && users.acceptsToken(id, ((Number) version).longValue(), roles)
        ? OAuth2TokenValidatorResult.success()
        : invalidToken();
  }

  static Set<Role> roles(Jwt jwt) {
    if (!(jwt.getClaims().get("roles") instanceof List<?> values)) {
      return Set.of();
    }
    Set<Role> result = EnumSet.noneOf(Role.class);
    for (Object value : values) {
      if (!(value instanceof String role)) {
        return Set.of();
      }
      try {
        result.add(Role.valueOf(role));
      } catch (IllegalArgumentException failure) {
        return Set.of();
      }
    }
    return result;
  }

  private static OAuth2TokenValidatorResult invalidToken() {
    return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
  }
}
