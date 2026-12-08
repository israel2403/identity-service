package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import java.util.Optional;
import java.util.UUID;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccount;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
class LoginAuthenticator {
  private final UserAccountRepository accounts;
  private final PasswordEncoder passwords;
  private final String dummyHash;

  LoginAuthenticator(UserAccountRepository accounts, PasswordEncoder passwords) {
    this.accounts = accounts;
    this.passwords = passwords;
    this.dummyHash = passwords.encode(UUID.randomUUID().toString());
  }

  Optional<UUID> authenticate(String email, String password) {
    var account = email == null ? Optional.<UserAccount>empty() : accounts.findByEmail(email);
    if (account.isEmpty()) {
      passwords.matches(password, dummyHash);
      return Optional.empty();
    }
    var user = account.get();
    return user.matchesPassword(password, passwords) ? Optional.of(user.getId()) : Optional.empty();
  }
}
