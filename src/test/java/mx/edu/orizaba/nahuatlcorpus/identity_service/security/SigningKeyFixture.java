package mx.edu.orizaba.nahuatlcorpus.identity_service.security;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

public record SigningKeyFixture(String privateLocation, String publicLocation) {
  public static SigningKeyFixture create(Path dir, String name) throws Exception {
    return create(dir, name, "secp384r1");
  }

  static SigningKeyFixture create(Path dir, String name, String curve)
      throws GeneralSecurityException, IOException {
    var generator = KeyPairGenerator.getInstance("EC");
    generator.initialize(new ECGenParameterSpec(curve));
    KeyPair key = generator.generateKeyPair();
    Path privateKey = Files.createTempFile(dir, name, ".pem");
    Path publicKey = Files.createTempFile(dir, name, ".pub.pem");
    privateKey.toFile().deleteOnExit();
    publicKey.toFile().deleteOnExit();
    writePem(privateKey, "PRIVATE KEY", key.getPrivate().getEncoded());
    writePem(publicKey, "PUBLIC KEY", key.getPublic().getEncoded());
    return new SigningKeyFixture(privateKey.toUri().toString(), publicKey.toUri().toString());
  }

  private static void writePem(Path file, String type, byte[] encoded) throws IOException {
    Files.writeString(file, "-----BEGIN " + type + "-----\n"
        + Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(encoded)
        + "\n-----END " + type + "-----\n");
  }
}
