-- A freed phone may still send the recordings it made before it was freed, until uploads_until
-- (90 days after the release, or the release itself when an admin marks the phone as stolen).
-- REPLACED: another phone signed in after this one went silent; it frees this one like a release.
ALTER TABLE identity_service.devices ADD COLUMN uploads_until TIMESTAMP WITH TIME ZONE;

UPDATE identity_service.devices SET uploads_until = released_at + interval '90 days' WHERE released_at IS NOT NULL;

ALTER TABLE identity_service.devices DROP CONSTRAINT devices_release_reason_check;
ALTER TABLE identity_service.devices ADD CONSTRAINT devices_release_reason_check
  CHECK (release_reason IN ('SIGNED_OUT', 'RELEASE_CODE', 'ADMIN', 'REPLACED'));
ALTER TABLE identity_service.devices ADD CONSTRAINT ck_devices_uploads
  CHECK ((released_at IS NULL) = (uploads_until IS NULL));

ALTER TABLE identity_service.device_releases DROP CONSTRAINT device_releases_kind_check;
ALTER TABLE identity_service.device_releases ADD CONSTRAINT device_releases_kind_check
  CHECK (kind IN ('SIGNED_OUT', 'RELEASE_CODE', 'ADMIN', 'REPLACED'));
