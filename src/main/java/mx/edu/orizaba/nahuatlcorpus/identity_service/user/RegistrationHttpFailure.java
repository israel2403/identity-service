package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

public class RegistrationHttpFailure extends RuntimeException {
  final int status;
  final String code;
  final String pointer;

  RegistrationHttpFailure(int status, String code, String pointer) {
    super("Registration request rejected");
    this.status = status;
    this.code = code;
    this.pointer = pointer;
  }
  public int status() {
    return status;
  }

  public String code() {
    return code;
  }

  public String pointer() {
    return pointer;
  }
}
