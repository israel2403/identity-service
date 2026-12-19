package mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** A phone with its own P-256 key, as the Android Keystore would make it. */
final class TestPhone {
  final UUID id = UUID.randomUUID();
  final String name;
  private final KeyPair keys;

  TestPhone(String name) {
    this.name = name;
    this.keys = generate();
  }

  String publicKey() {
    return Base64.getEncoder().encodeToString(keys.getPublic().getEncoded());
  }

  /** Login attributes with a fresh proof signed now. */
  Map<String, Object> login(String email, String password) {
    return login(email, password, Instant.now());
  }

  Map<String, Object> login(String email, String password, Instant signedAt) {
    var attributes = new HashMap<String, Object>();
    attributes.put("email", email);
    attributes.put("password", password);
    attributes.put("deviceId", id.toString());
    attributes.put("devicePublicKey", publicKey());
    attributes.put("deviceName", name);
    attributes.put("deviceSignedAt", signedAt.toString());
    attributes.put("deviceProof", sign(String.join("\n",
        "tepetl-device-login", id.toString(), email, signedAt.toString())));
    return attributes;
  }

  String sign(String message) {
    try {
      var signature = Signature.getInstance("SHA256withECDSA");
      signature.initSign(keys.getPrivate());
      signature.update(message.getBytes(StandardCharsets.UTF_8));
      return Base64.getEncoder().encodeToString(signature.sign());
    } catch (Exception failure) {
      throw new IllegalStateException(failure);
    }
  }

  static KeyPair generate() {
    return generate("secp256r1");
  }

  static KeyPair generate(String curve) {
    try {
      var generator = KeyPairGenerator.getInstance("EC");
      generator.initialize(new ECGenParameterSpec(curve));
      return generator.generateKeyPair();
    } catch (Exception failure) {
      throw new IllegalStateException(failure);
    }
  }
}
