package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class SessionConfiguration {
  @Bean
  Clock sessionClock() {
    return Clock.systemUTC();
  }
}
