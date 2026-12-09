package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

interface LoginRateLimiter {
  Attempt begin(String email, String address);

  interface Attempt extends AutoCloseable {
    void failed();

    @Override
    void close();
  }
}
