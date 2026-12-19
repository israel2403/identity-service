-- One row per (phone, account). A phone is identified by a random id it generates and the public
-- half of a key that never leaves it. An account may be signed in on one device at a time: the
-- device whose refresh tokens are still live (not revoked, not expired) and that was not released.
CREATE TABLE identity_service.devices (
  id UUID PRIMARY KEY,
  device_uid UUID NOT NULL,
  user_id UUID NOT NULL REFERENCES identity_service.user_accounts (id) ON DELETE CASCADE,
  public_key TEXT NOT NULL CHECK (char_length(public_key) BETWEEN 1 AND 1024),
  name VARCHAR(100) NOT NULL CHECK (char_length(btrim(name)) > 0),
  created_at TIMESTAMP WITH TIME ZONE NOT NULL,
  last_seen_at TIMESTAMP WITH TIME ZONE NOT NULL,
  pending_uploads INT NOT NULL DEFAULT 0 CHECK (pending_uploads >= 0),
  released_at TIMESTAMP WITH TIME ZONE,
  release_reason VARCHAR(16) CHECK (release_reason IN ('SIGNED_OUT', 'RELEASE_CODE', 'ADMIN')),
  CONSTRAINT uq_devices_phone_user UNIQUE (device_uid, user_id),
  CONSTRAINT ck_devices_release CHECK ((released_at IS NULL) = (release_reason IS NULL))
);

CREATE INDEX ix_devices_user ON identity_service.devices (user_id);

-- Sessions started before this migration have no device.
ALTER TABLE identity_service.refresh_tokens
  ADD COLUMN device_id UUID REFERENCES identity_service.devices (id) ON DELETE CASCADE;

CREATE INDEX ix_refresh_tokens_device ON identity_service.refresh_tokens (device_id);
