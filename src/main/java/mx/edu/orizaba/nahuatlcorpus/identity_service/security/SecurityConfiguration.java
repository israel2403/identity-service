package mx.edu.orizaba.nahuatlcorpus.identity_service.security;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiExceptionHandler;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiMedia;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.WebSecurityCustomizer;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfiguration {
  private static final String USERS = "/api/v1/users";

  @Bean
  SecurityFilterChain applicationChain(HttpSecurity http, JsonApiExceptionHandler jsonApi)
      throws Exception {
    AuthenticationEntryPoint unauthorized = (request, response, failure) -> {
      response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
      writeError(response, jsonApi,
          JsonApiFailure.header(ErrorCode.AUTHENTICATION_REQUIRED, HttpHeaders.AUTHORIZATION));
    };
    AccessDeniedHandler forbidden =
        (request, response, failure) -> writeError(
            response, jsonApi, new JsonApiFailure(ErrorCode.INSUFFICIENT_ROLE));

    var converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(jwt -> JwtConfiguration.roles(jwt).stream()
        .<GrantedAuthority>map(role -> new SimpleGrantedAuthority("ROLE_" + role.name()))
        .toList());

    return http.authorizeHttpRequests(rules -> rules
            .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
            .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
            .requestMatchers(HttpMethod.GET, "/actuator/prometheus", "/oauth2/jwks").permitAll()
            .requestMatchers(HttpMethod.POST, "/api/v1/sessions", "/api/v1/sessions/refresh").permitAll()
            .requestMatchers(HttpMethod.POST, "/api/v1/upload-grants").permitAll()
            .requestMatchers(HttpMethod.DELETE, "/api/v1/sessions/current").authenticated()
            .requestMatchers(HttpMethod.GET, USERS).hasRole("ADMIN")
            .requestMatchers(HttpMethod.HEAD, USERS).hasRole("ADMIN")
            // Unsupported collection methods reach the existing JSON:API method guard.
            .requestMatchers(USERS).permitAll()
            .requestMatchers(HttpMethod.GET, USERS + "/*/devices").authenticated()
            .requestMatchers(HttpMethod.PATCH, "/api/v1/devices/*").hasRole("ADMIN")
            .requestMatchers("/api/v1/devices/*", USERS + "/*/devices").permitAll()
            .requestMatchers(HttpMethod.GET, USERS + "/*").authenticated()
            .requestMatchers(HttpMethod.PATCH, USERS + "/*").authenticated()
            .requestMatchers(HttpMethod.HEAD, USERS + "/*").denyAll()
            // Let MVC report missing API routes and unsupported methods after the protected mappings.
            .requestMatchers("/api/v1/**").permitAll()
            .anyRequest().denyAll())
        .csrf(AbstractHttpConfigurer::disable)
        .requestCache(AbstractHttpConfigurer::disable)
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden))
        .oauth2ResourceServer(resource -> resource
            .authenticationEntryPoint(unauthorized)
            .accessDeniedHandler(forbidden)
            .jwt(jwt -> jwt.jwtAuthenticationConverter(converter)))
        .build();
  }

  @Bean
  WebSecurityCustomizer rejectedRequests(JsonApiExceptionHandler jsonApi) {
    return web -> web.requestRejectedHandler((request, response, failure) ->
        writeError(response, jsonApi, new JsonApiFailure(ErrorCode.INVALID_DOCUMENT)));
  }

  private static void writeError(
      HttpServletResponse response, JsonApiExceptionHandler jsonApi, JsonApiFailure failure) throws IOException {
    response.setStatus(failure.code().status());
    response.setContentType(JsonApiMedia.JSON_API);
    response.setHeader("Cache-Control", "no-store");
    response.setHeader("Vary", "Accept");
    response.getOutputStream().write(
        jsonApi.failureDocument(failure).getBytes(StandardCharsets.UTF_8));
  }
}
