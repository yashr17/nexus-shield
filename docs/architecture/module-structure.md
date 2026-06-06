# Module Structure

nexus-shield is a Maven multi-module project. The modules are organised into four strict dependency layers — no module may depend on a module in the same or higher layer.

---

## Repository layout

```
nexus-shield/
├── pom.xml                        Parent POM — dependency management, plugin config
├── nexus-common/                  Layer 0 — interfaces and constants
├── nexus-crypto/                  Layer 1 — crypto engine
├── nexus-audit/                   Layer 1 — audit system
├── nexus-shield-core/             Layer 2 — Spring integration
├── nexus-autoconfigure/           Layer 3 — Spring Boot autoconfiguration
├── nexus-starter/                 Layer 4 — distribution POM
└── nexus-shield-sample/           Reference application (not published)
```

---

## Layer 0 — `nexus-common`

**Purpose:** Shared contracts. Interfaces, DTOs, constants. Zero logic. Zero dependencies beyond the JDK.

**Key types:**

| Type | Kind | Description |
|---|---|---|
| `KeyProvider` | Interface | Contract between the crypto engine and any KMS |
| `AuditSink` | Interface | Write-only sink for audit events |
| `AuditEvent` | Record | Immutable per-request audit record |
| `ShieldContext` | Class | Per-request object carrying encryption metadata through the filter chain |
| `ShieldHeaders` | Constants | All `X-Shield-*` header name constants |
| `ShieldOutcome` | Enum | All possible outcomes for a shielded request |
| `FilterStage` | Enum | Which filter stage an event or error originated from |
| `KeyNotFoundException` | Exception | Thrown when a key ID is not found in the provider |
| `ShieldCryptoException` | Exception | Wraps all cryptographic failures |

Every other module depends on `nexus-common`. It is the only module visible to all layers.

---

## Layer 1 — `nexus-crypto`

**Purpose:** Pure Java cryptographic engine. No Spring. No Jakarta. No framework of any kind.

This constraint is enforced by the Maven dependency declarations and intentional — the same engine will be shared with a future WebFlux implementation without modification.

**Key types:**

| Type | Description |
|---|---|
| `ShieldCryptoEngine` | RSA-OAEP unwrap, HKDF extract/expand, AES-256-GCM encrypt/decrypt |
| `LocalKeyProvider` | In-memory RSA-2048 key pair. Production-blocked. Implements `KeyProvider`. |
| `HmacSigner` | HMAC-SHA256 sign and constant-time verify |

**`ShieldCryptoEngine` operations:**

- `resolveKeys(wrappedSecret, privateKey, context)` — RSA-OAEP decrypt → HKDF extract + expand → stores `req_key` and `res_key` in `ShieldContext`. Zeroes master secret and PRK immediately.
- `encrypt(plaintext, key, iv)` — AES-256-GCM encrypt
- `decrypt(ciphertext, key, iv)` — AES-256-GCM decrypt. Throws `ShieldCryptoException` on auth tag failure.

---

## Layer 1 — `nexus-audit`

**Purpose:** Audit event dispatch and sink implementations. No Spring. No knowledge of `nexus-crypto`.

**Key types:**

| Type | Description |
|---|---|
| `AuditDispatcher` | Async fan-out dispatcher. Bounded `LinkedBlockingQueue`. Discard policy on overflow — never blocks the request thread. |
| `Slf4jAuditSink` | Structured SLF4J log per event. Default sink, zero config. |
| `JdbcAuditSink` | Append-only JDBC INSERT. Schema auto-created on startup if missing. |

Multiple `AuditSink` beans are fanned out to by `AuditDispatcher`. A slow or throwing sink does not affect other sinks.

**JDBC schema (`nexus_audit_log`):**

```sql
CREATE TABLE nexus_audit_log (
  id             BIGSERIAL PRIMARY KEY,
  timestamp      TIMESTAMPTZ NOT NULL,
  endpoint       VARCHAR(500) NOT NULL,
  http_method    VARCHAR(10) NOT NULL,
  algorithm_id   VARCHAR(50),
  key_id         VARCHAR(200),
  client_fp      VARCHAR(64),
  status         INTEGER,
  encrypted      BOOLEAN,
  latency_ms     BIGINT,
  outcome_code   VARCHAR(50),
  exception_type VARCHAR(200)
);
```

---

## Layer 2 — `nexus-shield-core`

**Purpose:** Spring integration layer. Servlet filters, request/response wrappers, annotations, `ShieldContext` population. Depends on `nexus-common` and `nexus-crypto`.

**Filter types (in execution order):**

| Class | Order | Description |
|---|---|---|
| `AuditFilter` | 0 | Outermost filter. Wraps chain in try/finally. Emits `AuditEvent` on every request. |
| `ShieldContextFilter` | 1 | Validates shield headers, builds `ShieldContext`, enforces shielding model. |
| `KeyResolutionFilter` | 2 | Decodes `X-Shield-Secret`, calls `KeyProvider`, runs `ShieldCryptoEngine.resolveKeys`. |
| `SignatureVerificationFilter` | 3 | Optional. Verifies HMAC-SHA256 signature on ciphertext using `req_key`. |
| `DecryptionFilter` | 4 | AES-GCM decrypts request body. Wraps request in `DecryptedRequestWrapper`. |
| `EncryptionFilter` | 5 | Buffers response via `CapturedResponseWrapper`. AES-GCM encrypts with fresh IV. |

**Wrapper types:**

| Class | Description |
|---|---|
| `DecryptedRequestWrapper` | `HttpServletRequestWrapper` that serves the decrypted body as `InputStream` and `Reader`. Reports `X-Shield-Content-Type` as the effective `Content-Type` to Spring MVC. |
| `CapturedResponseWrapper` | `HttpServletResponseWrapper` that buffers the response body and prevents premature flushing. `EncryptionFilter` reads the buffer after `chain.doFilter` returns. |

**Annotation types:**

| Annotation | Description |
|---|---|
| `@Shielded` | Applied to class or method. Requires encrypted request. |
| `@Unshielded` | Applied to class or method. Explicitly excludes endpoint from shielding. |

---

## Layer 3 — `nexus-autoconfigure`

**Purpose:** Spring Boot autoconfiguration. Wires all beans with appropriate `@Conditional` guards. Users of `nexus-starter` never interact with this module directly.

**AutoConfiguration classes:**

| Class | Registered in `AutoConfiguration.imports` | Purpose |
|---|---|---|
| `ShieldCryptoAutoConfiguration` | Yes | Wires `ShieldCryptoEngine`, `LocalKeyProvider` (conditional), `HmacSigner`, `ShieldProperties`, `NexusShieldStartupValidator` |
| `ShieldFilterAutoConfiguration` | Yes | Registers all six `FilterRegistrationBean`s with correct ordering |
| `ShieldAuditAutoConfiguration` | Yes | Wires `AuditDispatcher`, `Slf4jAuditSink`, `JdbcAuditSink` (conditional on datasource) |
| `ShieldWebAutoConfiguration` | Yes | Registers `PublicKeyController` (`/nexus-shield/jwk`) |
| `ShieldActuatorAutoConfiguration` | Yes | Registers `NexusShieldHealthIndicator` (conditional on Actuator) |
| `ShieldMetricsAutoConfiguration` | Yes | Registers `MicrometerAuditSink` (conditional on Micrometer) |

**Key conditional patterns used:**

- `@ConditionalOnMissingBean(KeyProvider.class)` — `LocalKeyProvider` backs off when user provides their own
- `@ConditionalOnClass(name = "...")` — string form for optional dependencies (Actuator, Micrometer) that may not be on the classpath
- `@ConditionalOnBean(DataSource.class)` — `JdbcAuditSink` only wires when a datasource is present
- `@Profile("!(prod | production)")` — `LocalKeyProvider` blocked in production profiles

---

## Layer 4 — `nexus-starter`

**Purpose:** Distribution aggregator. POM-only — zero Java source files. Contains no logic.

Declares transitive dependencies on `nexus-autoconfigure` and `spring-boot-starter-web`. This is the only artifact consuming applications add to their `pom.xml`.

The separation of `nexus-autoconfigure` and `nexus-starter` follows Spring Boot convention and gives advanced users the option to depend on `nexus-autoconfigure` directly and selectively exclude specific auto-configurations without pulling in unused starter dependencies.

---

## `nexus-shield-sample`

Reference application. Demonstrates a minimal working integration: one `@Shielded` endpoint, one `@Unshielded` endpoint, CORS configuration for the browser client. Not published to Maven.
