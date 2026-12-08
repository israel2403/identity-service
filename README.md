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

Configure either `identity.jwt.jwk-set-uri` or `identity.jwt.public-key-location`
for JWT verification. The JWK Set accepts ES384. A local public key uses a
SubjectPublicKeyInfo PEM, such as `file:/path/to/public-key.pem`. Both the issuer
and audience are `nahuatl-corpus`. JWT issuing is a separate feature. When the
verification key is unconfigured, only anonymous registration and health
remain available.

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
