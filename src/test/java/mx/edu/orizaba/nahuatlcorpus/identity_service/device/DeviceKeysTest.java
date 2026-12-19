package mx.edu.orizaba.nahuatlcorpus.identity_service.device;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class DeviceKeysTest {
  private static final byte[] MESSAGE = "tepetl-device-login\nsynthetic".getBytes(StandardCharsets.UTF_8);

  @Test
  void acceptsAP256KeyAndItsSignature() throws Exception {
    var keys = generate("secp256r1");
    var key = DeviceKeys.parse(encode(keys)).orElseThrow();
    assertTrue(DeviceKeys.verify(key, MESSAGE, sign(keys, MESSAGE)));
  }

  @Test
  void rejectsOtherCurvesAndNonsense() throws Exception {
    assertTrue(DeviceKeys.parse(encode(generate("secp384r1"))).isEmpty());
    assertTrue(DeviceKeys.parse("not base64 !").isEmpty());
    assertTrue(DeviceKeys.parse(Base64.getEncoder().encodeToString(new byte[64])).isEmpty());
    var rsa = KeyPairGenerator.getInstance("RSA");
    rsa.initialize(2048);
    assertTrue(DeviceKeys.parse(Base64.getEncoder().encodeToString(rsa.generateKeyPair().getPublic().getEncoded()))
        .isEmpty());
  }

  @Test
  void rejectsASignatureFromAnotherKeyOrOverOtherBytes() throws Exception {
    var keys = generate("secp256r1");
    var key = DeviceKeys.parse(encode(keys)).orElseThrow();
    assertFalse(DeviceKeys.verify(key, MESSAGE, sign(generate("secp256r1"), MESSAGE)));
    assertFalse(DeviceKeys.verify(key, "other".getBytes(StandardCharsets.UTF_8), sign(keys, MESSAGE)));
    assertFalse(DeviceKeys.verify(key, MESSAGE, "%%%"));
    assertFalse(DeviceKeys.verify(key, MESSAGE, Base64.getEncoder().encodeToString(new byte[8])));
  }

  private static KeyPair generate(String curve) throws Exception {
    var generator = KeyPairGenerator.getInstance("EC");
    generator.initialize(new ECGenParameterSpec(curve));
    return generator.generateKeyPair();
  }

  private static String encode(KeyPair keys) {
    return Base64.getEncoder().encodeToString(keys.getPublic().getEncoded());
  }

  private static String sign(KeyPair keys, byte[] message) throws Exception {
    var signature = Signature.getInstance("SHA256withECDSA");
    signature.initSign(keys.getPrivate());
    signature.update(message);
    return Base64.getEncoder().encodeToString(signature.sign());
  }
}
