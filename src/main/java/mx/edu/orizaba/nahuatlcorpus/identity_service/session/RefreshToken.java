package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.regex.Pattern;

record RefreshToken(String value) {
  private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
  private static final Pattern FORMAT = Pattern.compile("[A-Za-z0-9_-]{43}");
  private static final SecureRandom RANDOM = new SecureRandom();

  static RefreshToken generate() {
    byte[] value = new byte[32];
    RANDOM.nextBytes(value);
    return new RefreshToken(ENCODER.encodeToString(value));
  }

  static Optional<RefreshToken> parse(String token) {
    if (!FORMAT.matcher(token).matches()) {
      return Optional.empty();
    }
    byte[] raw = Base64.getUrlDecoder().decode(token);
    return ENCODER.encodeToString(raw).equals(token)
        ? Optional.of(new RefreshToken(token))
        : Optional.empty();
  }

  byte[] hash() {
    try {
      return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII));
    } catch (NoSuchAlgorithmException failure) {
      throw new IllegalStateException("SHA-256 is unavailable");
    }
  }

  @Override
  public String toString() {
    return "RefreshToken[redacted]";
  }
}
