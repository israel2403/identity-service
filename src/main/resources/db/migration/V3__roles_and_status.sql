ALTER TABLE identity_service.user_accounts
  ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE'
    CHECK (status IN ('ACTIVE', 'DISABLED')),
  ADD COLUMN roles_version INT NOT NULL DEFAULT 0,
  ADD COLUMN version INT NOT NULL DEFAULT 0,
  ADD COLUMN created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
  ADD COLUMN updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
  ADD COLUMN default_variant VARCHAR(64);

CREATE TABLE identity_service.user_roles (
  user_id UUID NOT NULL REFERENCES identity_service.user_accounts (id) ON DELETE CASCADE,
  role VARCHAR(16) NOT NULL CHECK (role IN ('CONTRIBUTOR', 'SPECIALIST', 'ADMIN')),
  PRIMARY KEY (user_id, role)
);

INSERT INTO identity_service.user_roles (user_id, role)
SELECT id, 'CONTRIBUTOR' FROM identity_service.user_accounts;
