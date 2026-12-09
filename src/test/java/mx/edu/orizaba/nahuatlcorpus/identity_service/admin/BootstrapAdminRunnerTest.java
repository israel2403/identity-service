package mx.edu.orizaba.nahuatlcorpus.identity_service.admin;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.Set;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.RegistrationService;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.Role;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountRepository;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserStatus;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

class BootstrapAdminRunnerTest {
  @Test
  void onlyCreatesTheFirstAdmin() {
    var accounts = mock(UserAccountRepository.class);
    var registration = mock(RegistrationService.class);
    var jdbc = mock(JdbcTemplate.class);
    var env = new MockEnvironment()
        .withProperty("BOOTSTRAP_ADMIN_FULLNAME", "Synthetic administrator")
        .withProperty("BOOTSTRAP_ADMIN_EMAIL", "admin@example.invalid")
        .withProperty("BOOTSTRAP_ADMIN_PASSWORD", "synthetic test passphrase");
    when(accounts.hasRole(Role.ADMIN)).thenReturn(false, true);
    var runner = new BootstrapAdminRunner(accounts, registration, jdbc, env);

    runner.run(new DefaultApplicationArguments());
    runner.run(new DefaultApplicationArguments());

    verify(jdbc, times(2)).execute("SELECT pg_advisory_xact_lock(804471886664190211)");
    verify(registration).registerPrivileged(
        Map.of("fullname", "Synthetic administrator", "email", "admin@example.invalid",
            "password", "synthetic test passphrase"),
        Set.of(Role.ADMIN), UserStatus.ACTIVE);
  }

  @Test
  void existingAdminDoesNotRequireCredentialsAndMissingConfigurationFailsClosed() {
    var accounts = mock(UserAccountRepository.class);
    var registration = mock(RegistrationService.class);
    var runner = new BootstrapAdminRunner(accounts, registration, mock(JdbcTemplate.class), new MockEnvironment());
    when(accounts.hasRole(Role.ADMIN)).thenReturn(true, false);
    runner.run(new DefaultApplicationArguments());
    assertThrows(IllegalStateException.class, () -> runner.run(new DefaultApplicationArguments()));
    verifyNoInteractions(registration);
  }
}
