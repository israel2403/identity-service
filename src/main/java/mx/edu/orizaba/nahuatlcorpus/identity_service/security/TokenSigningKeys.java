package mx.edu.orizaba.nahuatlcorpus.identity_service.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import org.bouncycastle.asn1.sec.SECNamedCurves;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

@Component
public final class TokenSigningKeys {
  private final ECDSASigner signer;
  private final String activeKeyId;
  private final JWKSet publicKeys;

  public TokenSigningKeys(
      @Value("${identity.jwt.private-key-location:}") String privateLocation,
      @Value("${identity.jwt.previous-public-key-location:}") String previousLocation,
      ResourceLoader resources) {
    if (privateLocation.isBlank()) {
      if (!previousLocation.isBlank()) {
        throw new IllegalStateException("A previous JWT key requires an active signing key");
      }
      signer = null;
      activeKeyId = null;
      publicKeys = new JWKSet();
      return;
    }
    try {
      var factory = KeyFactory.getInstance("EC");
      var privateKey = (ECPrivateKey) factory.generatePrivate(new PKCS8EncodedKeySpec(
          readPem(resources, privateLocation, "PRIVATE KEY")));
      requireP384(privateKey);
      // Derive the public point from the PKCS#8 scalar so only one active PEM is needed.
      var point = SECNamedCurves.getByName("secp384r1").getG().multiply(privateKey.getS()).normalize();
      var publicKey = (ECPublicKey) factory.generatePublic(new ECPublicKeySpec(
          new ECPoint(point.getAffineXCoord().toBigInteger(), point.getAffineYCoord().toBigInteger()),
          privateKey.getParams()));
      var active = jwk(publicKey);
      activeKeyId = active.getKeyID();
      var keys = new ArrayList<JWK>();
      keys.add(active);
      if (!previousLocation.isBlank()) {
        var previous = (ECPublicKey) factory.generatePublic(new X509EncodedKeySpec(
            readPem(resources, previousLocation, "PUBLIC KEY")));
        requireP384(previous);
        var previousJwk = jwk(previous);
        if (!activeKeyId.equals(previousJwk.getKeyID())) {
          keys.add(previousJwk);
        }
      }
      publicKeys = new JWKSet(keys);
      signer = new ECDSASigner(privateKey);
    } catch (IOException | GeneralSecurityException | JOSEException | RuntimeException failure) {
      throw new IllegalStateException("Invalid JWT signing key configuration");
    }
  }

  boolean available() {
    return signer != null;
  }

  public JWKSet publicKeys() {
    return publicKeys;
  }

  String sign(JWSHeader.Builder header, JWTClaimsSet claims) throws JOSEException {
    var jwt = new SignedJWT(header.keyID(activeKeyId).build(), claims);
    jwt.sign(signer);
    return jwt.serialize();
  }

  private static ECKey jwk(ECPublicKey key) throws JOSEException {
    return new ECKey.Builder(Curve.P_384, key)
        .keyUse(KeyUse.SIGNATURE)
        .algorithm(JWSAlgorithm.ES384)
        .keyIDFromThumbprint()
        .build();
  }

  private static void requireP384(java.security.interfaces.ECKey key)
      throws GeneralSecurityException {
    var algorithm = AlgorithmParameters.getInstance("EC");
    algorithm.init(new ECGenParameterSpec("secp384r1"));
    var expected = algorithm.getParameterSpec(ECParameterSpec.class);
    var actual = key.getParams();
    if (!expected.getCurve().equals(actual.getCurve())
        || !expected.getGenerator().equals(actual.getGenerator())
        || !expected.getOrder().equals(actual.getOrder())
        || expected.getCofactor() != actual.getCofactor()) {
      throw new GeneralSecurityException("Expected a P-384 key");
    }
  }

  private static byte[] readPem(ResourceLoader resources, String location, String type)
      throws IOException {
    String start = "-----BEGIN " + type + "-----";
    String end = "-----END " + type + "-----";
    var resource = resources.getResource(location.startsWith("/") ? "file:" + location : location);
    try (var input = resource.getInputStream()) {
      String text = new String(input.readAllBytes(), StandardCharsets.US_ASCII).strip();
      if (!text.startsWith(start) || !text.endsWith(end)) {
        throw new IllegalArgumentException("Unexpected PEM type");
      }
      return Base64.getDecoder().decode(
          text.substring(start.length(), text.length() - end.length()).replaceAll("\\s+", ""));
    }
  }
}
