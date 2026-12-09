package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import java.util.Map;
import java.util.Set;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.ErrorCode;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiFailure;
import mx.edu.orizaba.nahuatlcorpus.identity_service.jsonapi.JsonApiValidationFailure;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RegistrationService {
  private final RegistrationValidator validator;
  private final PasswordEncoder encoder;
  private final UserAccountWriter writer;

  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  public CreatedUser register(Map<String, ?> attributes) {
    var input = validator.validate(attributes);
    String encoded = encoder.encode(input.pasword());
    try {
      return writer.create(input.fullName(), input.email(), encoded);
    } catch (DataIntegrityViolationException failure) {
      if (EmailConstraintClassifier.isDuplicate(failure)) {
        throw new DuplicateEmailException();
      }
      throw failure;
    }
  }

  @Transactional
  public UserView registerPrivileged(Map<String, ?> attributes, Set<Role> roles, UserStatus status) {
    ValidatedRegistration input;
    try {
      input = validator.validate(attributes);
    } catch (RegistrationValidationException failure) {
      throw new JsonApiValidationFailure(failure.violations().stream()
          .map(item -> JsonApiFailure.pointer(
              ErrorCode.valueOf(item.code()),
              item.code().equals("REQUIRED_FIELD") ? "/data/attributes" : "/data/attributes/" + item.field()))
          .toList());
    }
    try {
      return writer.create(input.fullName(), input.email(), encoder.encode(input.pasword()), roles, status);
    } catch (DataIntegrityViolationException failure) {
      if (EmailConstraintClassifier.isDuplicate(failure)) {
        throw JsonApiFailure.pointer(ErrorCode.EMAIL_ALREADY_REGISTERED, "/data/attributes/email");
      }
      throw failure;
    }
  }
}
