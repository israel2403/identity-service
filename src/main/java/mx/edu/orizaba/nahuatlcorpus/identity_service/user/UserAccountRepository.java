package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserAccountRepository extends JpaRepository<UserAccount, UUID>, JpaSpecificationExecutor<UserAccount> {
  @Query("select count(u) > 0 from UserAccount u where :role member of u.roles")
  boolean hasRole(@Param("role") Role role);

  Optional<UserAccount> findByEmail(String email);
}
