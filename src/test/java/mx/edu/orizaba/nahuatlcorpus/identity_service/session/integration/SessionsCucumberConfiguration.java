package mx.edu.orizaba.nahuatlcorpus.identity_service.session.integration;

import io.cucumber.spring.CucumberContextConfiguration;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.integration.RegistrationApiTestConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@CucumberContextConfiguration
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(RegistrationApiTestConfiguration.class)
public class SessionsCucumberConfiguration {
  @DynamicPropertySource
  static void keys(DynamicPropertyRegistry registry) {
    SessionApi.keys(registry);
  }
}
