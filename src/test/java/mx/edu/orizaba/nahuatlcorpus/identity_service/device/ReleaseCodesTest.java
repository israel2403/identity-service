package mx.edu.orizaba.nahuatlcorpus.identity_service.device;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.OptionalInt;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReleaseCodesTest {
  private static final UUID DEVICE = UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final UUID USER = UUID.randomUUID();
  private static final byte[] SECRET = secret();
  private static final long HOUR = 491_592; // 2026-01-30T00:00Z
  private static final Instant MADE = Instant.ofEpochSecond(HOUR * 3600 + 600);
  private final KeyPair keys = generate();
  private final ReleaseCodes.Holder holder = new ReleaseCodes.Holder(USER, DEVICE,
      Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()), SECRET);

  @Test
  void theTypedCodeMatchesTheDocumentedAlgorithm() {
    // HMAC-SHA256(secret, "tepetl-release-code\n<device>\n<hour>"), first 40 bits, Crockford base32;
    // the expected value was computed separately, so the phone can be checked against it.
    assertEquals("MEBDSXEJ", ReleaseCodes.shortCode(SECRET, DEVICE, HOUR));
  }

  @Test
  void aTypedCodeWorksForADayAndAcceptsHowPeopleTypeIt() {
    assertTrue(ReleaseCodes.verify("MEBDSXEJ", holder, MADE).isPresent());
    assertTrue(ReleaseCodes.verify(" mebd-sxej ", holder, MADE.plus(Duration.ofHours(23))).isPresent());
    assertEquals(OptionalInt.empty(), ReleaseCodes.verify("MEBDSXEJ", holder, MADE).orElseThrow().pendingUploads());
    assertTrue(ReleaseCodes.verify("MEBDSXEJ", holder, MADE.plus(Duration.ofHours(25))).isEmpty());
    assertEquals("0111", ReleaseCodes.normalize("oIL1"));
  }

  @Test
  void aTypedCodeFailsOnceThePhoneSignedInAgainOrWasReleased() {
    var signedInAgain = new ReleaseCodes.Holder(USER, DEVICE, holder.publicKey(), new byte[32]);
    assertTrue(ReleaseCodes.verify("MEBDSXEJ", signedInAgain, MADE).isEmpty());
    var released = new ReleaseCodes.Holder(USER, DEVICE, holder.publicKey(), null);
    assertTrue(ReleaseCodes.verify("MEBDSXEJ", released, MADE).isEmpty());
    assertTrue(ReleaseCodes.verify("MEBDSXE", holder, MADE).isEmpty());
    assertTrue(ReleaseCodes.verify("MEBDSXEU", holder, MADE).isEmpty());
  }

  @Test
  void aQrCodeCarriesThePendingCountAndIsSignedByThePhone() throws Exception {
    assertEquals("QNU_KGBqddxQ0ItA8H3hlA", ReleaseCodes.binding(SECRET, DEVICE));
    String code = qr(keys, USER, DEVICE, MADE, 12);
    assertEquals(OptionalInt.of(12), ReleaseCodes.verify(code, holder, MADE).orElseThrow().pendingUploads());
    assertTrue(ReleaseCodes.verify(code, holder, MADE.plus(Duration.ofHours(23))).isPresent());
  }

  @Test
  void aQrCodeIsRefusedWhenOldTamperedForgedOrForAnotherPhone() throws Exception {
    String code = qr(keys, USER, DEVICE, MADE, 12);
    assertTrue(ReleaseCodes.verify(code, holder, MADE.plus(Duration.ofHours(24))).isEmpty());
    assertTrue(ReleaseCodes.verify(code.replace(".12.", ".0."), holder, MADE).isEmpty());
    assertTrue(ReleaseCodes.verify(qr(generate(), USER, DEVICE, MADE, 12), holder, MADE).isEmpty());
    assertTrue(ReleaseCodes.verify(qr(keys, UUID.randomUUID(), DEVICE, MADE, 12), holder, MADE).isEmpty());
    assertTrue(ReleaseCodes.verify(qr(keys, USER, UUID.randomUUID(), MADE, 12), holder, MADE).isEmpty());
    var signedInAgain = new ReleaseCodes.Holder(USER, DEVICE, holder.publicKey(), new byte[32]);
    assertTrue(ReleaseCodes.verify(code, signedInAgain, MADE).isEmpty());
    var released = new ReleaseCodes.Holder(USER, DEVICE, holder.publicKey(), null);
    assertTrue(ReleaseCodes.verify(code, released, MADE).isEmpty());
    assertTrue(ReleaseCodes.verify(qr(keys, USER, DEVICE, MADE.plus(Duration.ofHours(1)), 1), holder, MADE)
        .isEmpty());
    assertTrue(ReleaseCodes.verify("TR1.x.y.z", holder, MADE).isEmpty());
    assertTrue(ReleaseCodes.verify("TR1." + DEVICE + ".abc.1.AAAA", holder, MADE).isEmpty());
  }

  static String qr(KeyPair keys, UUID user, UUID device, Instant issued, int pending) throws Exception {
    var signature = Signature.getInstance("SHA256withECDSA");
    signature.initSign(keys.getPrivate());
    signature.update(ReleaseCodes.qrMessage(user, device, issued.getEpochSecond(), pending,
        ReleaseCodes.binding(SECRET, device)));
    return String.join(".", "TR1", device.toString(), Long.toString(issued.getEpochSecond()),
        Integer.toString(pending), Base64.getUrlEncoder().withoutPadding().encodeToString(signature.sign()));
  }

  private static KeyPair generate() {
    try {
      var generator = KeyPairGenerator.getInstance("EC");
      generator.initialize(new ECGenParameterSpec("secp256r1"));
      return generator.generateKeyPair();
    } catch (Exception failure) {
      throw new IllegalStateException(failure);
    }
  }

  private static byte[] secret() {
    byte[] value = new byte[32];
    for (int i = 0; i < 32; i++) {
      value[i] = (byte) i;
    }
    return value;
  }
}
