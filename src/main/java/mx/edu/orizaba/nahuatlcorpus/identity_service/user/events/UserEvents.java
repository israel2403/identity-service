package mx.edu.orizaba.nahuatlcorpus.identity_service.user.events;

@FunctionalInterface
public interface UserEvents {
  void append(UserEventType type, UserSnapshot snapshot);
}
