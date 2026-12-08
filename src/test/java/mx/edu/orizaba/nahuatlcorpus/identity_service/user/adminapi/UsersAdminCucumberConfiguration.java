package mx.edu.orizaba.nahuatlcorpus.identity_service.user.adminapi;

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
public class UsersAdminCucumberConfiguration {
  @DynamicPropertySource
  static void key(DynamicPropertyRegistry registry) {
    AdminApiSupport.configureKey(registry);
  }
}
