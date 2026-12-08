package mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi;

import com.toedter.spring.hateoas.jsonapi.JsonApiErrors;
import com.toedter.spring.hateoas.jsonapi.JsonApiMediaTypeConfiguration;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.CreatedUser;
import mx.edu.orizaba.nahuatlcorpus.identity_service.user.RegisteredUserResource;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.hateoas.EntityModel;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class JsonApi {
  // Scoped mapper: no accidental changes to unrelated endpoint serialization.
  private static final JsonMapper DOCUMENTS = JsonMapper.builder().build();
  private final JsonMapper mapper;

  public JsonApi(AutowireCapableBeanFactory beanFactory) {
    // Configure the module AND its serializer instantiator through the library API.
    mapper =
        new JsonApiMediaTypeConfiguration(null, beanFactory)
            .configureJsonMapper(JsonMapper.builder())
            .build();
  }

  public String created(CreatedUser user) {
    return mapper.writeValueAsString(
        EntityModel.of(
            new RegisteredUserResource(user.id().toString(), user.fullname(), user.email())));
  }

  public String errors(JsonApiErrors errors) {
    return mapper.writeValueAsString(errors);
  }
  public String document(Object document) {
    return DOCUMENTS.writeValueAsString(document);
  }
}
