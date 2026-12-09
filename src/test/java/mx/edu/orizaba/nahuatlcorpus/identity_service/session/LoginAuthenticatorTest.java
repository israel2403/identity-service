package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccount;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

class LoginAuthenticatorTest {
  @Test
  void verifiesDummyHashForUnknownAndRealHashForWrongPassword() {
    var accounts = mock(UserAccountRepository.class);
    var passwords = mock(PasswordEncoder.class);
    when(passwords.encode(anyString())).thenReturn("synthetic-dummy-hash");
    when(accounts.findByEmail("known@example.invalid")).thenReturn(Optional.of(
        new UserAccount("Fixture user", "known@example.invalid", "synthetic-account-hash")));
    var auth = new LoginAuthenticator(accounts, passwords);
    String value = "synthetic wrong password";
    assertTrue(auth.authenticate("unknown@example.invalid", value).isEmpty());
    assertTrue(auth.authenticate("known@example.invalid", value).isEmpty());
    verify(passwords).matches(value, "synthetic-dummy-hash");
    verify(passwords).matches(value, "synthetic-account-hash");
  }
}
