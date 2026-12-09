package mx.edu.orizaba.nahuatlcorpus.identity_service;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.mock.env.MockEnvironment;

class IdentityServiceApplicationTest {

  @Test
  void forwardsCommandLineArgumentsToSpringBoot() {
    String[] args = {"--server.port=9090"};
    try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
      var context = mock(ConfigurableApplicationContext.class);
      when(context.getEnvironment()).thenReturn(new MockEnvironment());
      spring.when(() -> SpringApplication.run(IdentityServiceApplication.class, args)).thenReturn(context);
      IdentityServiceApplication.main(args);
      spring.verify(() -> SpringApplication.run(IdentityServiceApplication.class, args));
    }
  }

  @Test
  void closesContextAfterBootstrap() {
    String[] args = {"--spring.profiles.active=bootstrap-admin"};
    var context = mock(ConfigurableApplicationContext.class);
    var environment = new MockEnvironment();
    environment.setActiveProfiles("bootstrap-admin");
    when(context.getEnvironment()).thenReturn(environment);
    try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
      spring.when(() -> SpringApplication.run(IdentityServiceApplication.class, args)).thenReturn(context);
      IdentityServiceApplication.main(args);
      verify(context).close();
    }
  }
}
