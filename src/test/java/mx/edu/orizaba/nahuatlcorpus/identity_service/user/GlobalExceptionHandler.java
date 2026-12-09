package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiExceptionHandler;

class GlobalExceptionHandler extends JsonApiExceptionHandler {
  GlobalExceptionHandler(RegistrationJsonApi jsonApi) {
    super(jsonApi);
  }
}
