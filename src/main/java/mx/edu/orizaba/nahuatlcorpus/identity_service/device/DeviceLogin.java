package mx.edu.orizaba.nahuatlcorpus.identity_service.device;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

/**
 * What a phone sends with its login. [proof] signs {@link #message} with the phone's private key,
 * so the server knows the request comes from the phone that holds the key, not from someone who only
 * learned its id. [signedAt] limits how long a captured proof stays usable. [releaseCode], when not
 * null, is the code the account's other phone showed to free the account (see {@link ReleaseCodes}).
 */
public record DeviceLogin(UUID deviceUid, String publicKey, String name, String signedAt, Instant signedAtInstant,
    String proof, String releaseCode) {
  public static final String PURPOSE = "tepetl-device-login";

  public DeviceLogin(UUID deviceUid, String publicKey, String name, String signedAt, Instant signedAtInstant,
      String proof) {
    this(deviceUid, publicKey, name, signedAt, signedAtInstant, proof, null);
  }

  /** The exact bytes the phone signs: purpose, device id, email and time as sent, one per line. */
  public byte[] message(String email) {
    return String.join("\n", PURPOSE, deviceUid.toString(), email, signedAt).getBytes(StandardCharsets.UTF_8);
  }
}
