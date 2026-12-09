package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiMedia;

final class RegistrationMedia {
  static final String JSON_API = JsonApiMedia.JSON_API;

  private RegistrationMedia() {}

  static void check(String contentType, String accept) {
    try {
      JsonApiMedia.check(contentType, accept);
    } catch (JsonApiFailure failure) {
      var header = failure.code() == ErrorCode.UNSUPPORTED_MEDIA_TYPE
          ? RegistrationMediaException.Header.CONTENT_TYPE
          : RegistrationMediaException.Header.ACCEPT;
      throw new RegistrationMediaException(header);
    }
  }
}
