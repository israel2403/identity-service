package mx.edu.orizaba.nahuatlcorpus.identity_service.security;

import lombok.RequiredArgsConstructor;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApi;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class JwkController {
  private final TokenSigningKeys keys;
  private final JsonApi jsonApi;

  @GetMapping("/oauth2/jwks")
  public ResponseEntity<String> keys() {
    return ResponseEntity.ok()
        .header("Content-Type", "application/jwk-set+json")
        .header("Cache-Control", "public, max-age=300")
        .body(jsonApi.document(keys.publicKeys().toJSONObject(true)));
  }
}
