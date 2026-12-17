CREATE TABLE identity_service.outbox (
  seq BIGSERIAL PRIMARY KEY,
  event_id UUID NOT NULL UNIQUE,
  type TEXT NOT NULL,
  aggregate_id UUID NOT NULL,
  payload JSONB NOT NULL,
  created_at TIMESTAMPTZ NOT NULL,
  published_at TIMESTAMPTZ
);

CREATE INDEX outbox_unpublished_seq ON identity_service.outbox (seq)
  WHERE published_at IS NULL;

-- Exclude concurrent account and role writes while taking the baseline.
LOCK TABLE identity_service.user_accounts, identity_service.user_roles IN SHARE MODE;
SET LOCAL TIME ZONE 'UTC';

INSERT INTO identity_service.outbox (event_id, type, aggregate_id, payload, created_at)
SELECT gen_random_uuid(), 'UserRegistered', u.id, jsonb_build_object(
  'userId', u.id,
  'fullName', u.fullname,
  'roles', COALESCE((
    SELECT jsonb_agg(r.role ORDER BY r.role)
    FROM identity_service.user_roles r WHERE r.user_id = u.id
  ), '[]'::jsonb),
  'status', u.status,
  'defaultVariant', u.default_variant,
  'version', u.version,
  'createdAt', u.created_at,
  'updatedAt', u.updated_at
), u.created_at
FROM identity_service.user_accounts u
ORDER BY u.created_at, u.id;
