package mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi;

import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public final class JsonApiDocument {
  private static final JsonMapper JSON =
      JsonMapper.builder()
          .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
          .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
          .build();

  private JsonApiDocument() {}

  public static JsonNode resource(byte[] body, String type) {
    JsonNode root;
    try {
      root = JSON.readTree(body);
    } catch (JacksonException failure) {
      throw JsonApiFailure.pointer(ErrorCode.MALFORMED_JSON, null);
    }
    require(root != null && root.isObject(), "");
    require(!root.has("errors"), "");
    objectIfPresent(root, "meta", "/meta");
    linksIfPresent(root, "/links");
    if (root.has("jsonapi")) {
      JsonNode api = root.get("jsonapi");
      require(api.isObject(), "/jsonapi");
      require(!api.has("version") || api.get("version").isString(), "/jsonapi");
      objectIfPresent(api, "meta", "/jsonapi/meta");
      for (String name : Set.of("ext", "profile")) {
        if (api.has(name)) {
          require(api.get(name).isArray(), "/jsonapi/" + name);
          for (JsonNode value : api.get(name)) {
            require(value.isString(), "/jsonapi/" + name);
          }
        }
      }
    }

    // Relationships are not writable, so no included resource can have full linkage.
    if (root.has("included")) {
      require(root.get("included").isArray() && root.get("included").isEmpty(), "/included");
    }
    require(root.has("data"), "");
    JsonNode data = root.get("data");
    require(data.isObject(), "/data");
    require(data.has("type"), "/data");
    require(data.get("type").isString(), "/data/type");
    if (!type.equals(data.get("type").stringValue())) {
      throw JsonApiFailure.pointer(ErrorCode.RESOURCE_TYPE_CONFLICT, "/data/type");
    }

    return data;
  }

  public static JsonNode writableAttributes(JsonNode data) {
    require(!data.has("lid") || data.get("lid").isString(), "/data");
    objectIfPresent(data, "meta", "/data/meta");
    linksIfPresent(data, "/data/links");
    if (data.has("relationships")) {
      throw JsonApiFailure.pointer(ErrorCode.UNSUPPORTED_FIELD, "/data/relationships");
    }
    require(data.has("attributes"), "/data");
    require(data.get("attributes").isObject(), "/data/attributes");
    return data.get("attributes");
  }

  public static void linksIfPresent(JsonNode owner, String pointer) {
    if (!owner.has("links")) {
      return;
    }
    JsonNode links = owner.get("links");
    require(links.isObject(), pointer);
    for (JsonNode link : links) {
      if (link.isNull() || link.isString()) {
        continue;
      }
      require(link.isObject() && link.has("href") && link.get("href").isString(), pointer);
      objectIfPresent(link, "meta", pointer);
      for (String member : Set.of("rel", "title", "type")) {
        require(!link.has(member) || link.get(member).isString(), pointer);
      }
      if (link.has("describedby")) {
        JsonNode described = link.get("describedby");
        require(
            described.isString()
                || (described.isObject()
                    && described.has("href")
                    && described.get("href").isString()),
            pointer);
      }
      if (link.has("hreflang")) {
        JsonNode language = link.get("hreflang");
        require(language.isString() || language.isArray(), pointer);
        if (language.isArray()) {
          for (JsonNode value : language) {
            require(value.isString(), pointer);
          }
        }
      }
    }
  }

  public static void objectIfPresent(JsonNode node, String name, String pointer) {
    require(!node.has(name) || node.get(name).isObject(), pointer);
  }

  public static void require(boolean condition, String pointer) {
    if (!condition) {
      throw JsonApiFailure.pointer(ErrorCode.INVALID_DOCUMENT, pointer);
    }
  }
}
