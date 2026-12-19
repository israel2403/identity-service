-- Who freed a phone, how and why. One row per release; the devices row only keeps the latest.
CREATE TABLE identity_service.device_releases (
  id UUID PRIMARY KEY,
  device_id UUID NOT NULL REFERENCES identity_service.devices (id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES identity_service.user_accounts (id) ON DELETE CASCADE,
  kind VARCHAR(16) NOT NULL CHECK (kind IN ('SIGNED_OUT', 'RELEASE_CODE', 'ADMIN')),
  released_by UUID REFERENCES identity_service.user_accounts (id) ON DELETE SET NULL,
  note TEXT CHECK (note IS NULL OR char_length(note) BETWEEN 1 AND 500),
  created_at TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT ck_device_releases_admin_note CHECK ((kind = 'ADMIN') = (note IS NOT NULL))
);

CREATE INDEX ix_device_releases_user ON identity_service.device_releases (user_id, created_at DESC);

-- The outbox also carries notification requests for notification-service. They go to their own
-- topic and are only relayed when that is turned on, so account events never wait behind them.
ALTER TABLE identity_service.outbox
  ADD COLUMN stream VARCHAR(16) NOT NULL DEFAULT 'users' CHECK (stream IN ('users', 'notifications'));

DROP INDEX identity_service.outbox_unpublished_seq;
CREATE INDEX outbox_unpublished_seq ON identity_service.outbox (stream, seq) WHERE published_at IS NULL;
