package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import java.util.Set;
import lombok.RequiredArgsConstructor;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.events.UserEventType;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.events.UserEvents;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.events.UserSnapshot;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserAccountWriter {
  private final UserAccountRepository userAccountRepository;
  private final UserEvents events;

  @Transactional
  public CreatedUser create(String fullName, String canonicalEmail, String encodedPassword) {
    var account =
        userAccountRepository.saveAndFlush(
            new UserAccount(fullName, canonicalEmail, encodedPassword));
    events.append(UserEventType.REGISTERED, UserSnapshot.from(account));
    return new CreatedUser(account.getId(), account.getFullname(), account.getEmail());
  }

  @Transactional
  public UserView create(
      String fullname, String email, String encoded, Set<Role> roles, UserStatus status) {
    var account = userAccountRepository.saveAndFlush(
        new UserAccount(fullname, email, encoded, roles, status));
    events.append(UserEventType.REGISTERED, UserSnapshot.from(account));
    return UserView.from(account);
  }
}
