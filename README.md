# Identity Service

Identity Service stores accounts for the Náhuatl corpus. Flyway creates and migrates
the `identity_service` PostgreSQL schema.

## Users API

| Request | Access |
| --- | --- |
| `POST /api/v1/users` | Public registration assigns CONTRIBUTOR and preserves the registration response. Administrators can specify `roles` and `status` and receive a full resource with a `Location` header. |
| `GET /api/v1/users` | Administrators can filter by `filter[email]` and `filter[role]` and paginate with `page[size]` and `page[after]`. Follow `links.next` when present. |
| `GET /api/v1/users/{id}` and `GET /api/v1/users/me` | Account holders can read their own account. Administrators can also read other accounts by ID. |
| `PATCH /api/v1/users/{id}` | Send `data.id` and the current `data.meta.version`. Account holders can edit their name and default variant. Administrators can edit names, roles, and status. |

Send `application/vnd.api+json` for request bodies and in `Accept`. The
[error catalog](docs/error-catalog.json) defines the machine-readable error codes.
A change to roles or status invalidates older JWTs for the account.

## Sessions API

- `POST /api/v1/sessions` accepts a JSON:API `sessions` resource with `email` and
  `password` attributes. It returns a 15-minute access token and an opaque 30-day
  refresh token. The user is linked and included in the response.
- `POST /api/v1/sessions/refresh` accepts a `sessions` resource with a
  `refreshToken` attribute. Save the returned replacement. Reusing a revoked
  refresh token revokes the family, including any replacement.
- `DELETE /api/v1/sessions/current` requires an access token in the Bearer header
  and a `sessions` resource with a `refreshToken` attribute. It returns 204 after
  revoking the refresh token family. Short-lived access tokens expire normally.
- `GET /oauth2/jwks` publishes the public signing keys as a JWK Set for internal
  consumers.

Configure `identity.jwt.private-key-location` with an unencrypted PKCS#8 P-384 PEM
mounted from a Secret, such as `file:/path/to/signing-key.pem`. During rotation,
set `identity.jwt.previous-public-key-location` to the previous SubjectPublicKeyInfo
public PEM. The service validates both keys directly and issues tokens with the new
key. Remove the previous public key after outstanding access tokens expire. The
issuer and audience are `nahuatl-corpus`.

For verification without local signing, configure either `identity.jwt.jwk-set-uri`
or `identity.jwt.public-key-location`. Local signing and these external verification
settings are alternatives. Login and refresh cannot issue tokens without the signing key.

Within a 15-minute window, ten failed logins per normalized email and client
address or fifty failures across all emails from one address trigger HTTP 429
with `Retry-After`. Limits are kept in memory per replica. Tomcat resolves
`X-Forwarded-For` from trusted peers only. Set `identity.trusted-proxies` to the
proxy address regex for the deployment if it differs from the default K3s pod
range (`10.42.0.0/16`) and IPv4 loopback.

## Bootstrap the first administrator

Supply `BOOTSTRAP_ADMIN_EMAIL`, `BOOTSTRAP_ADMIN_FULLNAME` and
`BOOTSTRAP_ADMIN_PASSWORD` through the deployment's secret environment, with the
regular database configuration. Run the same application using the
`bootstrap-admin` profile. That profile runs Flyway and creates the first ADMIN
without starting the web server, then exits. If an ADMIN already exists, the job
exits successfully without needing credentials. Use a dedicated address when
creating the initial administrator.

## Checks

```sh
./mvnw -q verify
./mvnw -q checkstyle:check
```

The full suite requires Docker for PostgreSQL Testcontainers.

## Structured logs

Console logs use ECS JSON. Set `LOG_ENVIRONMENT` to the deployment environment
and use `LOG_FORMAT=` (an empty value) for plain text locally. Requests echo a
validated or generated `X-Request-Id`. Search for the same value in the
`request.id` log field. Request-completion messages include only the response
status; API error identifiers and documents retain their existing format.

When phase 3 event producers and consumers are wired for correlation, the
producer will carry the originating ID in the Kafka record header
`request-id`. The consumer will validate it, set `request.id` while processing
and clear it afterward. This phase changes HTTP correlation only.
