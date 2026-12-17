package mx.edu.orizaba.nahuatlcorpus.identity_service.user.events;

public enum UserEventType {
  REGISTERED("UserRegistered"),
  UPDATED("UserUpdated");

  private final String wireName;

  UserEventType(String wireName) {
    this.wireName = wireName;
  }

  String wireName() {
    return wireName;
  }
}
