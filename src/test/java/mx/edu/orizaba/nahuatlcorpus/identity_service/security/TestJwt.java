package mx.edu.orizaba.nahuatlcorpus.identity_service.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.io.IOException;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Set;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.Role;

public final class TestJwt {
  private final KeyPair key;

  public TestJwt() {
    try {
      var generator = KeyPairGenerator.getInstance("EC");
      generator.initialize(new ECGenParameterSpec("secp384r1"));
      key = generator.generateKeyPair();
    } catch (GeneralSecurityException failure) {
      throw new IllegalStateException("Unable to initialize test key", failure);
    }
  }

  public String publicKeyLocation() {
    try {
      var file = Files.createTempFile("identity-test-public", ".pem");
      file.toFile().deleteOnExit();
      Files.writeString(file, "-----BEGIN PUBLIC KEY-----\n"
          + Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(key.getPublic().getEncoded())
          + "\n-----END PUBLIC KEY-----\n");
      return file.toUri().toString();
    } catch (IOException failure) {
      throw new IllegalStateException("Unable to write test public key", failure);
    }
  }

  public String sign(UUID user, int version, Role role) {
    return sign(user, version, Set.of(role), "nahuatl-corpus", "nahuatl-corpus", Instant.now().plusSeconds(300));
  }

  public String sign(UUID user, int version, Set<Role> roles, String issuer, String audience, Instant expiresAt) {
    var claims = new JWTClaimsSet.Builder()
        .subject(user.toString())
        .issuer(issuer)
        .audience(audience)
        .expirationTime(Date.from(expiresAt))
        .claim("roles", roles.stream().map(Role::name).toList())
        .claim("ver", version)
        .build();
    var token = new SignedJWT(new JWSHeader(JWSAlgorithm.ES384), claims);
    try {
      token.sign(new ECDSASigner((ECPrivateKey) key.getPrivate()));
      return token.serialize();
    } catch (JOSEException failure) {
      throw new IllegalStateException("Unable to sign test JWT", failure);
    }
  }
}
