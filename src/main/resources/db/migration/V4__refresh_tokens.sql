CREATE TABLE identity_service.refresh_tokens (
  id UUID PRIMARY KEY,
  family_id UUID NOT NULL,
  user_id UUID NOT NULL REFERENCES identity_service.user_accounts (id) ON DELETE CASCADE,
  roles_version INT NOT NULL,
  token_hash BYTEA NOT NULL UNIQUE CHECK (octet_length(token_hash) = 32),
  device VARCHAR(100),
  issued_at TIMESTAMP WITH TIME ZONE NOT NULL,
  expires_at TIMESTAMP WITH TIME ZONE NOT NULL CHECK (expires_at > issued_at),
  rotated_at TIMESTAMP WITH TIME ZONE,
  revoked_at TIMESTAMP WITH TIME ZONE,
  replaced_by UUID REFERENCES identity_service.refresh_tokens (id)
);

CREATE INDEX ix_refresh_tokens_family ON identity_service.refresh_tokens (family_id);
CREATE INDEX ix_refresh_tokens_user ON identity_service.refresh_tokens (user_id);
