package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.concurrent.atomic.AtomicReference;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.RemoteIpValve;
import org.apache.catalina.valves.ValveBase;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.tomcat.autoconfigure.TomcatServerProperties;
import org.springframework.boot.tomcat.autoconfigure.TomcatWebServerFactoryCustomizer;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.autoconfigure.ServerProperties;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

class TrustedClientAddressTest {
  @Test
  void usesForwardedAddressFromKong() throws Exception {
    assertEquals("192.0.2.30", clientAddress("10.42.0.17", "198.51.100.20, 192.0.2.30"));
  }

  @Test
  void ignoresForwardedAddressFromUntrustedPeers() throws Exception {
    assertEquals("192.0.2.40", clientAddress("192.0.2.40", "192.0.2.30"));
    assertEquals("10.43.0.17", clientAddress("10.43.0.17", "192.0.2.30"));
    assertEquals("192.168.1.66", clientAddress("192.168.1.66", "192.0.2.30"));
  }

  private static String clientAddress(String peer, String forwardedFor) throws Exception {
    var environment = new StandardEnvironment();
    for (var source : new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yaml"))) {
      environment.getPropertySources().addFirst(source);
    }
    var binder = Binder.get(environment);
    var server = binder.bind("server", Bindable.of(ServerProperties.class)).get();
    var tomcat = binder.bind("server.tomcat", Bindable.of(TomcatServerProperties.class)).get();
    var factory = new TomcatServletWebServerFactory();
    new TomcatWebServerFactoryCustomizer(environment, server, tomcat, new WebProperties()).customize(factory);
    var valve = factory.getEngineValves().stream()
        .filter(RemoteIpValve.class::isInstance)
        .map(RemoteIpValve.class::cast)
        .findFirst().orElseThrow();

    var observed = new AtomicReference<String>();
    valve.setNext(new ValveBase() {
      @Override
      public void invoke(Request request, Response response) {
        observed.set(request.getRemoteAddr());
      }
    });
    var coyote = new org.apache.coyote.Request();
    coyote.getMimeHeaders().addValue("X-Forwarded-For").setString(forwardedFor);
    var request = new Request(new Connector(), coyote);
    request.setRemoteAddr(peer);
    valve.invoke(request, new Response(new org.apache.coyote.Response()));
    return observed.get();
  }
}
