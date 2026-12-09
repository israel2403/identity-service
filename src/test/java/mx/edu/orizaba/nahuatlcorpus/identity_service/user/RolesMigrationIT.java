package mx.edu.orizaba.nahuatlcorpus.identity_service.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.DriverManager;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
class RolesMigrationIT {
  @Container
  static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

  @Test
  void migratesExistingAccountToActiveContributor() throws Exception {
    var prior = Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    prior.target("2").load().migrate();
    var id = UUID.randomUUID();
    try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        var insert = connection.prepareStatement("""
            INSERT INTO identity_service.user_accounts (id, fullname, email, password_hash)
            VALUES (?, 'Synthetic account', 'older@example.invalid', 'encoded-placeholder')
            """)) {
      insert.setObject(1, id);
      assertEquals(1, insert.executeUpdate());
    }

    assertEquals(1, prior.target("3").load().migrate().migrationsExecuted);
    try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        var select = connection.prepareStatement("""
            SELECT a.status, a.roles_version, a.version, a.created_at, a.updated_at, r.role
            FROM identity_service.user_accounts a JOIN identity_service.user_roles r ON r.user_id = a.id
            WHERE a.id = ?
            """)) {
      select.setObject(1, id);
      try (var row = select.executeQuery()) {
        assertTrue(row.next());
        assertEquals("ACTIVE", row.getString("status"));
        assertEquals(0, row.getInt("roles_version"));
        assertEquals(0, row.getInt("version"));
        assertEquals("CONTRIBUTOR", row.getString("role"));
        assertNotNull(row.getTimestamp("created_at"));
        assertNotNull(row.getTimestamp("updated_at"));
      }
    }
  }
}
