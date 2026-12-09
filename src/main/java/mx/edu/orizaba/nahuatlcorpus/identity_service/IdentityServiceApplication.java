package mx.edu.orizaba.nahuatlcorpus.identity_service;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.core.env.Profiles;

@SpringBootApplication
public class IdentityServiceApplication {

  public static void main(String[] args) {
    var context = SpringApplication.run(IdentityServiceApplication.class, args);
    if (context.getEnvironment().acceptsProfiles(Profiles.of("bootstrap-admin"))) {
      context.close();
    }
  }
}
