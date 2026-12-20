package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

/** Limits failed attempts per key (an email, or a phone for upload grants) and address. */
public interface LoginRateLimiter {
  Attempt begin(String email, String address);

  interface Attempt extends AutoCloseable {
    void failed();

    @Override
    void close();
  }
}
