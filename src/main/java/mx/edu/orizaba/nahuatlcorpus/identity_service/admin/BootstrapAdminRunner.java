package mx.edu.orizaba.nahuatlcorpus.identity_service.admin;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.RegistrationService;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.Role;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserAccountRepository;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserStatus;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("bootstrap-admin")
@RequiredArgsConstructor
public class BootstrapAdminRunner implements ApplicationRunner {
  private final UserAccountRepository accounts;
  private final RegistrationService registration;
  private final JdbcTemplate jdbc;
  private final Environment environment;

  @Override
  @Transactional
  public void run(ApplicationArguments arguments) {
    try {
      // Serialize simultaneous bootstrap jobs until the account transaction commits.
      jdbc.execute("SELECT pg_advisory_xact_lock(804471886664190211)");
      if (accounts.hasRole(Role.ADMIN)) {
        return;
      }
      Map<String, String> input = new HashMap<>();
      input.put("email", environment.getRequiredProperty("BOOTSTRAP_ADMIN_EMAIL"));
      input.put("password", environment.getRequiredProperty("BOOTSTRAP_ADMIN_PASSWORD"));
      input.put("fullname", environment.getRequiredProperty("BOOTSTRAP_ADMIN_FULLNAME"));
      registration.registerPrivileged(input, Set.of(Role.ADMIN), UserStatus.ACTIVE);
    } catch (RuntimeException failure) {
      throw new IllegalStateException("Admin bootstrap failed");
    }
  }
}
