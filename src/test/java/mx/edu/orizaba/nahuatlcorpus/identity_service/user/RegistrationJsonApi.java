package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApi;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;

class RegistrationJsonApi extends JsonApi {
  RegistrationJsonApi(AutowireCapableBeanFactory beanFactory) {
    super(beanFactory);
  }
}
