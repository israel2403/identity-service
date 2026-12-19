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
import mx.edu.orizaba.nahuatlcorpus.identity_service.device.ReleaseCodes;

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

  /** The QR form of a release code, as the phone shows it without signal. */
  String releaseQr(UUID user, String base64Secret, Instant issuedAt, int pendingUploads) {
    try {
      var signature = Signature.getInstance("SHA256withECDSA");
      signature.initSign(keys.getPrivate());
      signature.update(String.join("\n", "tepetl-device-release", user.toString(), id.toString(),
          Long.toString(issuedAt.getEpochSecond()), Integer.toString(pendingUploads),
          ReleaseCodes.binding(Base64.getDecoder().decode(base64Secret), id)).getBytes(StandardCharsets.UTF_8));
      return String.join(".", "TR1", id.toString(), Long.toString(issuedAt.getEpochSecond()),
          Integer.toString(pendingUploads), Base64.getUrlEncoder().withoutPadding().encodeToString(signature.sign()));
    } catch (Exception failure) {
      throw new IllegalStateException(failure);
    }
  }

  /** The typed form, from the secret the phone got at its latest sign-in. */
  String releaseShortCode(String base64Secret, Instant now) {
    return ReleaseCodes.shortCode(Base64.getDecoder().decode(base64Secret), id, now.getEpochSecond() / 3600);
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
