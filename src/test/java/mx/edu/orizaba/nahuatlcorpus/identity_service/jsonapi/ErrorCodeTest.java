package mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ErrorCodeTest {
  @Test
  void matchesTheExportedCatalogExactly() throws Exception {
    var mapper = JsonMapper.builder().build();
    var actual = Arrays.stream(ErrorCode.values())
        .map(code -> Map.of("code", code.name(), "status", code.status(), "title", code.title()))
        .toList();
    assertEquals(mapper.readTree(Files.readString(Path.of("docs/error-catalog.json"))),
        mapper.valueToTree(actual));
  }
}
