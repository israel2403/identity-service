-- A phone without signal frees its account for another phone with a release code. Both forms of
-- the code depend on release_secret, which the phone receives at sign-in and which is replaced at
-- every sign-in and cleared at release: a code stops working once the phone signs in again, and a
-- photo of a used code can't free the phone a second time.
ALTER TABLE identity_service.devices
  ADD COLUMN release_secret BYTEA CHECK (release_secret IS NULL OR octet_length(release_secret) = 32);
