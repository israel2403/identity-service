package mx.edu.orizaba.nahuatlcorpus.identity_service.device;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Codes a phone without signal shows so its account can be signed in on another phone.
 *
 * <p>QR form: {@code TR1.<deviceId>.<issuedAt epoch seconds>.<pendingUploads>.<signature>}, the
 * signature (SHA256withECDSA, base64url without padding) made with the phone's device key over
 * {@link #qrMessage}, which includes {@link #binding} of the release secret.
 *
 * <p>Typed form: 8 Crockford base32 characters, the first 40 bits of
 * HMAC-SHA256(release secret, {@link #shortMessage}) for the hour it was made. The phone gets the
 * secret at sign-in.
 *
 * <p>Both are valid for 24 hours and need the secret from the phone's latest sign-in, so a code made
 * before it, or already used, frees nothing.
 */
public final class ReleaseCodes {
  public static final Duration VALIDITY = Duration.ofHours(24);
  private static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
  private static final Pattern SHORT = Pattern.compile("[0-9A-Z]{8}");
  private static final long HOUR = 3600;

  private ReleaseCodes() {}

  /** What the code says about the phone it frees. */
  public record Release(OptionalInt pendingUploads) {}

  /** The phone that would be freed, as the server knows it. */
  public record Holder(UUID user, UUID deviceUid, String publicKey, byte[] releaseSecret) {
    @Override
    public String toString() {
      return "Holder[" + deviceUid + "]";
    }
  }

  public static Optional<Release> verify(String code, Holder holder, Instant now) {
    String value = code.strip();
    if (value.startsWith("TR1.")) {
      return verifyQr(value, holder, now);
    }
    return verifyShort(value, holder, now);
  }

  public static byte[] qrMessage(UUID user, UUID deviceUid, long issuedAt, int pendingUploads, String binding) {
    return String.join("\n", "tepetl-device-release", user.toString(), deviceUid.toString(),
        Long.toString(issuedAt), Integer.toString(pendingUploads), binding).getBytes(StandardCharsets.UTF_8);
  }

  /** Base64url (no padding) of the first 16 bytes of HMAC-SHA256(secret, "tepetl-release-binding\n<device>"). */
  public static String binding(byte[] secret, UUID deviceUid) {
    byte[] mac = hmac(secret, ("tepetl-release-binding\n" + deviceUid).getBytes(StandardCharsets.UTF_8));
    return Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(mac, 16));
  }

  public static byte[] shortMessage(UUID deviceUid, long hour) {
    return String.join("\n", "tepetl-release-code", deviceUid.toString(), Long.toString(hour))
        .getBytes(StandardCharsets.UTF_8);
  }

  /** The typed code for [hour] (epoch seconds / 3600). */
  public static String shortCode(byte[] secret, UUID deviceUid, long hour) {
    byte[] mac = hmac(secret, shortMessage(deviceUid, hour));
    long bits = 0;
    for (int i = 0; i < 5; i++) {
      bits = (bits << 8) | (mac[i] & 0xff);
    }
    var code = new StringBuilder(8);
    for (int shift = 35; shift >= 0; shift -= 5) {
      code.append(ALPHABET.charAt((int) ((bits >>> shift) & 31)));
    }
    return code.toString();
  }

  /** Accepts what people type: lower case, spaces and dashes, and O, I, L for 0, 1, 1. */
  static String normalize(String typed) {
    return typed.toUpperCase(Locale.ROOT).replaceAll("[\\s-]", "")
        .replace('O', '0').replace('I', '1').replace('L', '1');
  }

  private static Optional<Release> verifyQr(String value, Holder holder, Instant now) {
    String[] parts = value.split("\\.", -1);
    if (parts.length != 5) {
      return Optional.empty();
    }
    try {
      if (!UUID.fromString(parts[1]).equals(holder.deviceUid())) {
        return Optional.empty();
      }
      long issuedAt = Long.parseLong(parts[2]);
      int pending = Integer.parseInt(parts[3]);
      if (holder.releaseSecret() == null || pending < 0 || !fresh(Instant.ofEpochSecond(issuedAt), now)) {
        return Optional.empty();
      }
      String signature = Base64.getEncoder().encodeToString(Base64.getUrlDecoder().decode(parts[4]));
      var key = DeviceKeys.parse(holder.publicKey());
      if (key.isEmpty() || !DeviceKeys.verify(key.get(),
          qrMessage(holder.user(), holder.deviceUid(), issuedAt, pending,
              binding(holder.releaseSecret(), holder.deviceUid())), signature)) {
        return Optional.empty();
      }
      return Optional.of(new Release(OptionalInt.of(pending)));
    } catch (IllegalArgumentException failure) {
      return Optional.empty();
    }
  }

  private static Optional<Release> verifyShort(String value, Holder holder, Instant now) {
    String typed = normalize(value);
    if (holder.releaseSecret() == null || !SHORT.matcher(typed).matches()) {
      return Optional.empty();
    }
    byte[] given = typed.getBytes(StandardCharsets.US_ASCII);
    long newest = now.plus(Duration.ofHours(1)).getEpochSecond() / HOUR;
    long oldest = now.minus(VALIDITY).getEpochSecond() / HOUR;
    boolean match = false;
    for (long hour = oldest; hour <= newest; hour++) {
      byte[] expected = shortCode(holder.releaseSecret(), holder.deviceUid(), hour).getBytes(StandardCharsets.US_ASCII);
      match |= MessageDigest.isEqual(expected, given);
    }
    return match ? Optional.of(new Release(OptionalInt.empty())) : Optional.empty();
  }

  /** Made less than 24 hours ago, allowing for the phone's clock. */
  private static boolean fresh(Instant issuedAt, Instant now) {
    return !issuedAt.isAfter(now.plus(DevicePolicy.CLOCK_TOLERANCE))
        && issuedAt.isAfter(now.minus(VALIDITY));
  }

  private static byte[] hmac(byte[] secret, byte[] message) {
    try {
      var mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret, "HmacSHA256"));
      return mac.doFinal(message);
    } catch (GeneralSecurityException failure) {
      throw new IllegalStateException("HmacSHA256 is not available", failure);
    }
  }
}
