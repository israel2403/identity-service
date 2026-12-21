package mx.edu.orizaba.nahuatlcorpus.identity_service.session;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;
import mx.edu.orizaba.nahuatlcorpus.identity_service.device.DevicePolicy;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApi;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiErrorController;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiMedia;
import mx.edu.orizaba.nahuatlcorpus.identity_service.security.SecurityConfiguration;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.RegistrationController;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.RegistrationService;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserController;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest({SessionController.class, RegistrationController.class, UserController.class,
    JsonApiErrorController.class})
@Import({JsonApi.class, SecurityConfiguration.class, DevicePolicy.class, AppVersionPolicy.class})
class JsonApiFallbackTest {
  private final MockMvc mvc;

  @MockitoBean
  private SessionService sessions;
  @MockitoBean
  private RefreshTokenService refreshTokens;
  @MockitoBean
  private RegistrationService registration;
  @MockitoBean
  private UserService users;
  @MockitoBean
  private JwtDecoder decoder;

  @Autowired
  JsonApiFallbackTest(MockMvc mvc) {
    this.mvc = mvc;
  }

  @ParameterizedTest
  @ValueSource(strings = {JsonApiMedia.JSON_API, "text/html"})
  void unknownApiPathReturnsJsonApi(String accept) throws Exception {
    error(mvc.perform(get("/api/v1/unknown").header("Accept", accept)),
        ErrorCode.RESOURCE_NOT_FOUND);
  }

  @ParameterizedTest
  @ValueSource(strings = {JsonApiMedia.JSON_API, "text/html"})
  void unsupportedSessionMethodsReturnAllow(String accept) throws Exception {
    for (String path : new String[] {"/api/v1/sessions", "/api/v1/sessions/refresh"}) {
      error(mvc.perform(get(path).header("Accept", accept)), ErrorCode.METHOD_NOT_ALLOWED)
          .andExpect(header().string("Allow", "POST"));
    }
    error(mvc.perform(get("/api/v1/sessions/current").header("Accept", accept)),
        ErrorCode.METHOD_NOT_ALLOWED).andExpect(header().string("Allow", "DELETE"));
  }

  @ParameterizedTest
  @ValueSource(strings = {JsonApiMedia.JSON_API, "text/html"})
  void userCollectionRemainsProtected(String accept) throws Exception {
    error(mvc.perform(get("/api/v1/users").header("Accept", accept)),
        ErrorCode.AUTHENTICATION_REQUIRED).andExpect(header().string("WWW-Authenticate", "Bearer"));
  }

  @Test
  void unrelatedProtectedPathsAndUserHeadsRemainProtected() throws Exception {
    error(mvc.perform(get("/private").header("Accept", "text/html")),
        ErrorCode.AUTHENTICATION_REQUIRED);
    mvc.perform(head("/api/v1/users/me")).andExpect(status().isUnauthorized());
  }

  @Test
  void rejectedSecurityRequestUsesJsonApi() throws Exception {
    error(mvc.perform(get("/api/v1/sessions;invalid").header("Accept", "text/html")),
        ErrorCode.INVALID_DOCUMENT);
  }

  @Test
  void existingMediaChecksStillApply() throws Exception {
    error(mvc.perform(post("/api/v1/sessions").contentType("text/plain").content("invalid")),
        ErrorCode.UNSUPPORTED_MEDIA_TYPE);
    error(mvc.perform(post("/api/v1/sessions").contentType(JsonApiMedia.JSON_API)
        .header("Accept", "text/html").content("{}")), ErrorCode.NOT_ACCEPTABLE);
    error(mvc.perform(get("/api/v1/users").header("Accept", "text/html")
        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))),
        ErrorCode.NOT_ACCEPTABLE);
  }

  @Test
  void containerErrorDispatchNeverExposesExceptionDetails() throws Exception {
    for (ErrorCode code : new ErrorCode[] {ErrorCode.RESOURCE_NOT_FOUND, ErrorCode.INTERNAL_ERROR,
        ErrorCode.NOT_ACCEPTABLE, ErrorCode.UNSUPPORTED_MEDIA_TYPE}) {
      error(mvc.perform(get("/error").header("Accept", "text/html")
          .with(request -> {
            request.setDispatcherType(DispatcherType.ERROR);
            request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, code.status());
            request.setAttribute(RequestDispatcher.ERROR_MESSAGE, "private fixture");
            request.setAttribute(RequestDispatcher.ERROR_EXCEPTION,
                new IllegalStateException("private fixture"));
            return request;
          })), code)
          .andExpect(content().string(org.hamcrest.Matchers.not(
              org.hamcrest.Matchers.containsString("private fixture"))));
    }
  }

  private static ResultActions error(ResultActions result, ErrorCode code) throws Exception {
    return result.andExpect(status().is(code.status()))
        .andExpect(content().contentType(JsonApiMedia.JSON_API))
        .andExpect(jsonPath("$.jsonapi.version").value("1.1"))
        .andExpect(jsonPath("$.errors[0].status").value(Integer.toString(code.status())))
        .andExpect(jsonPath("$.errors[0].code").value(code.name()))
        .andExpect(jsonPath("$.errors[0].id").isString())
        .andExpect(jsonPath("$.errors[0].title").value(code.title()))
        .andExpect(jsonPath("$.trace").doesNotExist())
        .andExpect(jsonPath("$.message").doesNotExist());
  }
}
