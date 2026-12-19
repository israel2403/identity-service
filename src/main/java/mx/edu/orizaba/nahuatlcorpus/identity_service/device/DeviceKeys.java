package mx.edu.orizaba.nahuatlcorpus.identity_service.device;

import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Optional;

/**
 * Device keys are EC P-256 (what the Android Keystore creates on every supported phone), sent as
 * base64 X.509 SubjectPublicKeyInfo. Signatures are SHA256withECDSA in DER form, base64.
 */
public final class DeviceKeys {
  private static final ECParameterSpec P256 = p256();

  private DeviceKeys() {}

  public static Optional<PublicKey> parse(String base64) {
    try {
      var key = KeyFactory.getInstance("EC")
          .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(base64)));
      if (!(key instanceof ECPublicKey ec) || !isP256(ec.getParams())) {
        return Optional.empty();
      }
      return Optional.of(key);
    } catch (IllegalArgumentException | GeneralSecurityException failure) {
      return Optional.empty();
    }
  }

  public static boolean verify(PublicKey key, byte[] message, String base64Signature) {
    try {
      var signature = Signature.getInstance("SHA256withECDSA");
      signature.initVerify(key);
      signature.update(message);
      return signature.verify(Base64.getDecoder().decode(base64Signature));
    } catch (IllegalArgumentException | GeneralSecurityException failure) {
      return false;
    }
  }

  private static boolean isP256(ECParameterSpec params) {
    return params.getCurve().equals(P256.getCurve())
        && params.getOrder().equals(P256.getOrder())
        && params.getGenerator().equals(P256.getGenerator())
        && params.getCofactor() == P256.getCofactor();
  }

  private static ECParameterSpec p256() {
    try {
      var parameters = AlgorithmParameters.getInstance("EC");
      parameters.init(new ECGenParameterSpec("secp256r1"));
      return parameters.getParameterSpec(ECParameterSpec.class);
    } catch (GeneralSecurityException failure) {
      throw new IllegalStateException("P-256 is not available", failure);
    }
  }
}
