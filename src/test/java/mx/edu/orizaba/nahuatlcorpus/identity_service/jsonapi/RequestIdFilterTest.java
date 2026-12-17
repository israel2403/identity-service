package mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import jakarta.servlet.ServletException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestIdFilterTest {
  @Test
  void acceptsValidIdsAndReplacesMissingAndMalformedIds() throws Exception {
    assertEquals("abc12345-test", request("abc12345-test", 401));
    String generated = request(null, 200);
    String replacement = request("invalid id", 400);
    assertEquals(generated, UUID.fromString(generated).toString());
    assertEquals(replacement, UUID.fromString(replacement).toString());
    assertNotEquals(generated, replacement);
  }

  @Test
  void clearsTheIdAfterAnException() {
    var filter = new RequestIdFilter();
    assertThrows(ServletException.class,
        () -> filter.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(),
            (request, response) -> {
              throw new ServletException("Fixture failure");
            }));
    assertNull(MDC.get("request.id"));
  }

  private String request(String id, int status) throws Exception {
    var request = new MockHttpServletRequest("GET", "/api/v1/fixture");
    if (id != null) {
      request.addHeader("X-Request-Id", id);
    }
    var response = new MockHttpServletResponse();
    new RequestIdFilter().doFilter(request, response, (req, res) -> {
      assertEquals(response.getHeader("X-Request-Id"), MDC.get("request.id"));
      response.setStatus(status);
    });
    assertNull(MDC.get("request.id"));
    return response.getHeader("X-Request-Id");
  }
}
