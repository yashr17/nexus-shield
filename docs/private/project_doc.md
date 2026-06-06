# nexus-shield — Full Project Documentation

> Generated from planning session. Use this document to onboard a new chat, share with collaborators, or export as reference documentation.

---

## Table of Contents

1. [The Three Foundational Questions](#1-the-three-foundational-questions)
2. [Origin — What We Started With](#2-origin--what-we-started-with)
3. [The Pivot — Why We Started Fresh](#3-the-pivot--why-we-started-fresh)
4. [The Crypto Flow](#4-the-crypto-flow)
5. [The Wire Format (Locked)](#5-the-wire-format-locked)
6. [Module Structure](#6-module-structure)
7. [The Filter Chain](#7-the-filter-chain)
8. [The Shielding Model](#8-the-shielding-model)
9. [Scopes](#9-scopes)
10. [Full Feature Set by Version](#10-full-feature-set-by-version)
11. [Assumptions](#11-assumptions)
12. [Constraints](#12-constraints)
13. [Dependencies](#13-dependencies)
14. [Architecture Decisions (ADR Summary)](#14-architecture-decisions-adr-summary)
15. [Milestone Plan](#15-milestone-plan)
16. [Timeline and Estimation](#16-timeline-and-estimation)
17. [Documentation Plan](#17-documentation-plan)
18. [Current Status](#18-current-status)

---

## 1. The Three Foundational Questions

These three questions must be answerable at every stage of the project. Answer them before every milestone and notice how the answers sharpen over time.

### What is it?

nexus-shield is a Spring Boot starter library that provides application-layer payload encryption for Java microservices. It intercepts inbound and outbound HTTP traffic at the filter level, decrypts requests before they reach the application code, and re-encrypts responses before they leave — using a hybrid cryptographic scheme combining RSA-OAEP for key transport and AES-256-GCM for bulk encryption, with HKDF-derived directional keys. It requires no changes to business logic, integrates via a single Maven dependency, and is configurable entirely through `application.yml`.

### Why does it exist?

TLS protects data in transit between network hops — client to load balancer, load balancer to gateway, gateway to service. But TLS terminates at infrastructure boundaries. The moment it terminates, the payload is plaintext — visible to reverse proxies, log aggregators, APM tools, cloud provider infrastructure, and anyone with access to the runtime environment.

For organisations in regulated industries — fintech, banking, healthcare, legal — this is a real and largely unsolved problem. Compliance frameworks like PCI-DSS, HIPAA, and GDPR mandate protection of sensitive data, but the tooling that exists addresses transport security, not application-layer confidentiality. API gateways like Kong and AWS API Gateway provide routing, rate limiting, and authentication — but they terminate TLS and therefore see plaintext payloads.

nexus-shield closes this gap. It moves the encryption boundary from the network layer into the application layer, so that infrastructure components can carry the traffic but can never read it.

### What does it guarantee?

nexus-shield guarantees that the plaintext content of a shielded payload exists within the application process boundary and nowhere else. Any infrastructure component that handles the HTTP request or response will observe only encrypted bytes. It cannot reconstruct the plaintext without the RSA private key, which never leaves the configured KMS boundary.

**nexus-shield explicitly does not guarantee:**
- Protection against a compromised JVM process
- Protection against a malicious or vulnerable application dependency
- Protection of data once persisted to a database or written to a file
- Protection of metadata: endpoint paths, HTTP methods, request sizes, or timing information

The guarantee is cryptographic, not architectural. It relies on the computational infeasibility of breaking AES-256-GCM without the key, and RSA-OAEP without the private key.

---

## 2. Origin — What We Started With

The original project `nexus-auth-mesh` was a Spring Cloud Gateway providing:
- Centralised JWT authentication and authorisation
- Rate limiting (Resilience4j)
- Circuit breaking (Resilience4j)
- Load balancing
- Payload encryption and decryption (AES session keys stored in Redis)
- `nexus-idp` — identity provider module
- `nexus-wallet` — reference downstream microservice
- `nexus-gateway` — entry point

**Tech stack:** Java, Spring Cloud Gateway, Project Reactor (reactive/Netty), Redis, PostgreSQL.

---

## 3. The Pivot — Why We Started Fresh

### What was wrong with nexus-auth-mesh

The core feature set — JWT auth, rate limiting, circuit breaking, load balancing — is a solved problem. Kong, AWS API Gateway, Apigee, and Azure API Management do all of this at enterprise scale. There was no differentiation.

The original crypto had two critical flaws:
1. **The AES key was sent in plain text in response headers** — destroying the zero-knowledge guarantee. Every reverse proxy, log aggregator, and APM tool capturing response headers would have both the ciphertext and the key.
2. **The same AES key and IV were reused for both request and response** — AES-GCM has a catastrophic failure mode on IV reuse: an attacker can XOR two ciphertexts encrypted with the same (key, IV) pair and recover both plaintexts.

### What was genuinely novel

**Application-layer payload encryption with session-scoped AES keys.** Every API gateway does TLS. None of them prevent infrastructure from reading the payload after TLS termination. This was the one differentiated idea worth building around.

### The decision

Drop all gateway features. Drop nexus-auth entirely. Start fresh as a focused library. Rename to **nexus-shield**.

---

## 4. The Crypto Flow

### Why hybrid (RSA + AES)?

- **RSA alone** is too slow for bulk payload encryption and has size limits
- **AES alone** has no secure mechanism for key exchange without a pre-shared secret
- **Hybrid** — RSA for key transport, AES for bulk encryption — is the industry standard (it's how TLS works internally)

### Why RSA-OAEP, not raw RSA?

Raw RSA is deterministic and malleable. RSA-OAEP adds randomised padding making it semantically secure — two encryptions of the same plaintext produce different ciphertexts. Never use raw RSA for encryption.

### Why HKDF?

You never use a random secret directly as an AES key. HKDF (RFC 5869) takes the master secret and a context label and produces a cryptographically independent derived key. The `req` and `res` labels produce two keys that are mathematically unrelated even though they came from the same secret.

### The full flow

**Phase 1 — Key setup (once per server lifecycle)**
1. Server generates RSA-OAEP 2048-bit key pair
2. Private key → stored in Vault (never leaves KMS boundary)
3. Public key → served at `/nexus-shield/jwk` as JWK Set

**Phase 2 — Request (per request)**
1. Client generates random 32-byte master secret via CSPRNG
2. Client derives two keys via HKDF:
   - `req_key = HKDF-SHA256(master_secret, "nexus-shield-req-v1", 32 bytes)`
   - `res_key = HKDF-SHA256(master_secret, "nexus-shield-res-v1", 32 bytes)`
3. Client generates random 96-bit IV
4. Client encrypts payload: `AES-GCM(req_key, IV, body)`
5. Client wraps master secret: `RSA-OAEP(server_public_key, master_secret)`
6. Client sends: ciphertext in body, wrapped secret in `X-Shield-Secret`, IV in `X-Shield-IV`

**Server processing**
1. `KeyResolutionFilter` sends `X-Shield-Secret` to Vault Transit engine
2. Vault decrypts using private key → returns `master_secret` (private key never leaves Vault)
3. Server runs same HKDF derivation → arrives at same `req_key` and `res_key`
4. `DecryptionFilter` decrypts body: `AES-GCM(req_key, IV, ciphertext)` → plain JSON
5. Controller executes with plain JSON

**Phase 3 — Response (per request)**
1. Server generates fresh random 96-bit `res_IV` (never reuse request IV)
2. `EncryptionFilter` encrypts: `AES-GCM(res_key, res_IV, response_body)`
3. Server sends: ciphertext in body, `res_IV` in `X-Shield-IV` header
4. `X-Shield-Secret` is NOT included in response — `res_key` is never transmitted
5. Client already has `master_secret` → derives same `res_key` locally → decrypts

### What travels on the wire vs what never does

| Travels | Never travels |
|---|---|
| Ciphertext (body) | master_secret (plaintext) |
| `RSA-OAEP(master_secret)` | req_key |
| Request IV | res_key |
| Response IV | RSA private key |
| Algorithm identifier | |

### HKDF label constants (locked)

```
req_key label: "nexus-shield-req-v1"
res_key label: "nexus-shield-res-v1"
```

The `-v1` suffix is load-bearing. v2 ECDH uses `-v2` labels. A v1 client and v2 server will produce different keys — the mismatch is detectable and the error is clean.

### Algorithm suite comparison

| | RSA-OAEP + HKDF (NS-1, v1) | ECDH + HKDF (NS-2, v2) | Pre-shared session key |
|---|---|---|---|
| Scope | Request | Request | Session |
| Server state needed | None | None | Yes (KMS/Redis) |
| Forward secrecy | No | Yes | No |
| Client complexity | Low | Medium | Medium |
| Per-request overhead | ~200µs RSA | ~20µs ECDH | ~1µs AES only |
| Key compromise impact | All past requests exposed | Current request only | All session requests |

---

## 5. The Wire Format (Locked)

### Content type

```
application/vnd.nexus-shield
```

### Request headers

| Header | Value | Required |
|---|---|---|
| `X-Shield-Version` | `1` | Yes |
| `X-Shield-Alg` | `NS-1` | Yes |
| `X-Shield-Key-Id` | `ns-{16 hex chars}` | Yes |
| `X-Shield-Secret` | `base64url(RSA-OAEP(master_secret))` | Yes |
| `X-Shield-IV` | `base64url(12-byte random IV)` | Yes |
| `X-Shield-Content-Type` | inner content type of the plaintext payload (e.g. `application/json`) | Yes |
| `X-Shield-Sig` | `base64url(HMAC-SHA256(ciphertext))` | Optional |

### Response headers

| Header | Value | Notes |
|---|---|---|
| `X-Shield-Version` | `1` | Always |
| `X-Shield-Alg` | `NS-1` | Always |
| `X-Shield-Key-Id` | `ns-{16 hex chars}` | Always |
| `X-Shield-IV` | `base64url(fresh 12-byte server-generated IV)` | Always |
| `X-Shield-Content-Type` | inner content type of the plaintext response (e.g. `application/json`) | Always |
| `X-Shield-Rotate` | `true` | Only during key rotation window |

### Reserved headers (not enforced in v1)

| Header | Reserved for |
|---|---|
| `X-Shield-Nonce` | v2 — replay protection |
| `X-Shield-Mode` | v3 — zero-knowledge mode flag |

### Payload binary layout

```
base64url( [ AES-GCM ciphertext (variable, same length as plaintext) ][ GCM auth tag (16 bytes fixed) ] )
```

JCE outputs the raw ciphertext + tag natively — no manual framing needed. The entire byte sequence is then base64url-encoded (no padding) before being written to the HTTP body.

### Two content types

The outer `Content-Type` header is always `application/vnd.nexus-shield` — it signals that the body is an NS-1 encrypted payload. The inner content type (the type of the plaintext payload before encryption / after decryption) is carried separately in `X-Shield-Content-Type`. This mirrors the JWE `cty` claim pattern.

### Encoding rules

- All binary values in headers: `base64url`, no padding (RFC 4648 §5) — no `+`, `/`, or `=`
- **Request and response body:** AES-GCM output encoded as `base64url` without padding — body is text, not raw binary
- IV: always 12 bytes (96-bit) — AES-GCM standard
- GCM auth tag: always 16 bytes (128-bit) — non-configurable
- Request IV ≠ Response IV, always
- `X-Shield-Secret` absent on response — `res_key` is never transmitted

### Algorithm suite identifiers

| ID | Algorithm | Status |
|---|---|---|
| `NS-1` | RSA-OAEP-SHA256 (2048-bit) + AES-256-GCM + HKDF-SHA256 | v1 — active |
| `NS-2` | ECDH-P256 + AES-256-GCM + HKDF-SHA256 | v2 — reserved |

### Key ID format

```
ns-{first 16 bytes of SHA-256(DER-encoded public key), hex-lowercase}
```

Example: `ns-a3f2e891c04d7b56`

Deterministic from the public key — client can verify without a round trip.

### `/nexus-shield/jwk` endpoint

Returns a JWK Set (RFC 7517). Always a set, even with one key — rotation window (two keys) is a non-breaking change.

```json
{
  "keys": [
    {
      "kty": "RSA",
      "use": "enc",
      "alg": "RSA-OAEP-256",
      "kid": "ns-a3f2e891c04d7b56",
      "n": "<base64url(modulus)>",
      "e": "AQAB"
    }
  ]
}
```

Response headers: `Cache-Control: public, max-age=3600`. Unauthenticated by default.

### Error response format

```json
{
  "error": {
    "code": "DECRYPTION_FAILED",
    "message": "Payload decryption failed. Verify the request was encrypted with the current server public key.",
    "timestamp": "2026-03-19T10:00:00Z",
    "requestId": "b3f2a1c9-..."
  }
}
```

### Error code catalogue

| Code | HTTP Status | Meaning |
|---|---|---|
| `MISSING_SHIELD_HEADERS` | 400 | Required headers absent on a shielded endpoint |
| `UNSUPPORTED_ALGORITHM` | 400 | `X-Shield-Alg` value unknown to this library version |
| `ALGORITHM_NOT_PERMITTED` | 400 | Algorithm known but not in server's allowed list |
| `INVALID_SIGNATURE` | 400 | HMAC verification failed — payload tampered |
| `MALFORMED_SECRET` | 400 | `X-Shield-Secret` not valid base64url |
| `MALFORMED_IV` | 400 | `X-Shield-IV` not valid base64url or wrong length |
| `KEY_NOT_FOUND` | 404 | `kid` in `X-Shield-Key-Id` unknown to this server |
| `DECRYPTION_FAILED` | 422 | AES-GCM decryption produced authentication failure |
| `KEY_PROVIDER_UNAVAILABLE` | 503 | KMS/Vault unreachable — temporary |
| `SHIELD_DISABLED` | — | Audit event only — global shield is off |
| `BYPASS_ACTIVE` | — | Audit event only — endpoint bypass is active |

### Reserved header constants class

All header names live in `ShieldHeaders` in `nexus-common` as `public static final String` fields. Every filter references these constants, never hardcoded strings.

```
X-Shield-Version, X-Shield-Alg, X-Shield-Key-Id,
X-Shield-Secret, X-Shield-IV, X-Shield-Content-Type,
X-Shield-Sig, X-Shield-Rotate,
X-Shield-Nonce (reserved), X-Shield-Mode (reserved)
```

---

## 6. Module Structure

### Repository layout

```
nexus-shield/
├── nexus-common/          Layer 0 — interfaces, constants, DTOs. No dependencies.
├── nexus-crypto/          Layer 1 — pure Java crypto engine. No Spring.
├── nexus-audit/           Layer 1 — AuditEvent, AuditSink SPI. No Spring.
├── nexus-shield-core/     Layer 2 — filter chain, annotations, wrappers.
├── nexus-autoconfigure/   Layer 3 — @AutoConfiguration, bean wiring, conditions.
├── nexus-starter/         Layer 4 — POM only. What users add to pom.xml.
└── docs/
    ├── architecture/
    │   └── decisions/     ADR-001 through ADR-005
    ├── wire-format.md
    ├── security-model.md
    ├── configuration-reference.md
    ├── getting-started.md
    └── roadmap.md
```

### Dependency rule

**A module may only depend on modules in layers below it.**

```
nexus-starter
      ↓
nexus-autoconfigure
      ↓            ↓           ↓
nexus-shield-core  nexus-audit  nexus-crypto
      ↓            ↓           ↓
      └────────────┴───────────┘
                   ↓
            nexus-common
```

### Layer descriptions

| Layer | Module(s) | Rule |
|---|---|---|
| 0 — Contracts | `nexus-common` | Interfaces, DTOs, constants only. No logic. No dependencies. |
| 1 — Engines | `nexus-crypto`, `nexus-audit` | Pure implementations. No Spring. No knowledge of each other. |
| 2 — Integration | `nexus-shield-core` | Spring enters here. Filters, annotations, wrappers. |
| 3 — Assembly | `nexus-autoconfigure` | Wires everything via Spring autoconfiguration. Depends on all lower layers. |
| 4 — Distribution | `nexus-starter` | POM only. No Java code. Transitive dependency aggregator. |

### Key interface locations (all in `nexus-common`)

- `KeyProvider` — single contract between crypto engine and KMS
- `ShieldContext` — per-request object carrying encryption metadata through filter chain
- `AuditSink` — write-only sink for audit events. No query method. No delete method.

### Why `nexus-autoconfigure` is split from `nexus-starter`

`nexus-autoconfigure` contains the autoconfiguration logic. `nexus-starter` is a POM-only aggregator. This separation lets advanced users depend on `nexus-autoconfigure` directly and exclude specific auto-configurations, while normal users get the opinionated zero-config path via `nexus-starter`.

---

## 7. The Filter Chain

### Why Servlet (Tomcat) not Reactive (Netty)?

nexus-shield is **CPU-bound**, not I/O-bound. AES-GCM encryption and decryption are synchronous CPU work. Reactive Netty is designed for I/O-bound workloads where threads sit idle waiting for network responses. Doing CPU-heavy crypto on Netty's event loop threads would require `publishOn(Schedulers.boundedElastic())` — adding complexity and context-switching overhead with no benefit.

**Decision: imperative Servlet model, Spring MVC, Tomcat for v1. WebFlux support via a parallel `WebFilter` implementation in v2.**

The `nexus-crypto` module has zero framework dependencies by design — the crypto engine is shared between both implementations. Only the integration layer differs.

### The six filters in order

#### Inbound (request path)

**Filter 1 — `ShieldContextFilter` (order 1)**
- Reads incoming request headers
- Determines whether this endpoint is shielded (pattern → annotation → default-mode)
- Builds the `ShieldContext` and stores in ThreadLocal
- **Early gate:** rejects requests missing required headers on shielded endpoints with `400 MISSING_SHIELD_HEADERS` before any downstream filter runs
- No-op and `chain.doFilter()` immediately for unshielded endpoints
- Clears `ShieldContext` in a `finally` block after full chain execution

**Filter 2 — `KeyResolutionFilter` (order 2)**
- Takes `kid` from `ShieldContext`
- Calls `KeyProvider.resolve()` — I/O operation isolated from crypto
- Sends `X-Shield-Secret` to Vault Transit engine → receives `master_secret`
- Runs HKDF derivation: `req_key` and `res_key`
- Stores unwrapped keys in `ShieldContext`
- Fails with `503 KEY_PROVIDER_UNAVAILABLE` + `Retry-After: 30` on KMS unavailability
- Fails with `404 KEY_NOT_FOUND` if `kid` is unknown

**Filter 3 — `SignatureVerificationFilter` (order 3)**
- Optional — only active when `nexus.shield.signing.enabled: true`
- Verifies HMAC-SHA256 on the **encrypted blob** before decryption
- Uses constant-time comparison (`MessageDigest.isEqual`) — prevents timing attacks
- Rejects with `400 INVALID_SIGNATURE` on failure
- **Runs before decryption** — never spend CPU decrypting an unverified payload

**Filter 4 — `DecryptionFilter` (order 4)**
- Reads body bytes from stream and base64url-decodes them to recover raw ciphertext
- AES-GCM decryption using `req_key` and `X-Shield-IV` from `ShieldContext`
- Produces `DecryptedRequestWrapper` — re-exposes decrypted bytes as fresh `InputStream`, reports `X-Shield-Content-Type` value as the effective `Content-Type` to Spring MVC
- Both `getInputStream()` and `getReader()` overridden to return decrypted content
- Fails with `422 DECRYPTION_FAILED` on AES-GCM authentication failure or malformed base64

#### `chain.doFilter()` — controller executes here with plain JSON

#### Outbound (response path)

**Filter 5 — `EncryptionFilter` (order 5)**
- Uses `CapturedResponseWrapper` to buffer response body and capture the controller's `Content-Type` before either hits the socket
- After `chain.doFilter()` returns: reads buffer, AES-GCM encrypts with `res_key` and fresh `res_IV`, base64url-encodes the result
- Writes base64url-encoded ciphertext to real response output stream
- Sets response headers: `Content-Type: application/vnd.nexus-shield`, `X-Shield-IV: res_IV`, `X-Shield-Content-Type: <captured inner type>`
- **Skips encryption on non-2xx responses** — error bodies must be readable by clients
- Skips encryption on unshielded endpoints

**Filter 6 — `AuditFilter` (order 6)**
- Runs last, after encryption
- Wraps `chain.doFilter()` in try-finally — audit event emitted regardless of outcome
- Emits `AuditEvent` to `AuditDispatcher` asynchronously
- Records: exception type and failed filter stage if request never reached controller
- **Never fails the request** — a failed audit write logs a warning and increments a metric

### `ShieldContext` threading model

Stored in `ThreadLocal` (Servlet model). Cleared in `finally` block in `ShieldContextFilter`. WebFlux v2 implementation uses Reactor `Context` instead — the context object itself is identical, only storage and retrieval differs.

### What does NOT have a filter

`@Sensitive` field-level encryption is **not a filter**. It is AOP on controller method parameters and return values, running after Jackson deserialization (inbound) and before Jackson serialization (outbound). By the time a `@Sensitive` DTO reaches the controller, the whole-payload filter has already decrypted the outer envelope. Field-level is a second, finer-grained pass.

---

## 8. The Shielding Model

### Three layers of control

**Layer 1 — Global default mode** (`nexus.shield.default-mode`)

```yaml
nexus:
  shield:
    default-mode: opt-in    # opt-in (default) or opt-out
```

- `opt-in`: endpoints are unshielded unless annotated `@Shielded` — safe for brownfield adoption
- `opt-out`: all endpoints are shielded unless annotated `@Unshielded` — recommended for greenfield

**Layer 2 — Pattern-based config**

```yaml
nexus:
  shield:
    shielded-patterns:
      - /api/payments/**
      - /api/users/**
    unshielded-patterns:
      - /actuator/**
      - /public/**
```

No annotations required. Evaluated before annotations.

**Layer 3 — Annotations**

```java
@Shielded          // endpoint requires encrypted request
@Unshielded        // endpoint explicitly excluded from shielding
```

Applicable at class level (all endpoints) or method level (specific endpoint).

### Precedence chain in `ShieldContextFilter`

```
Is path in unshielded-patterns?   → no shielding, pass through
Is path in shielded-patterns?     → shield it
Is @Unshielded on method/class?   → no shielding, pass through
Is @Shielded on method/class?     → shield it
Fall back to default-mode setting
```

### Global kill switch

```yaml
nexus:
  shield:
    enabled: true    # default — set to false to disable entirely
```

When `false`:
- All filters are registered but immediately call `chain.doFilter()` — complete no-op
- Startup banner displayed (cannot be suppressed)
- Health indicator reports `OUT_OF_SERVICE` (not `DOWN` — deliberate config, not failure)
- Every request emits `AuditEvent` with outcome code `SHIELD_DISABLED`

### Debug and bypass features

**Plaintext logging (dev/UAT only)**

```yaml
nexus:
  shield:
    debug:
      log-plaintext: true
      log-headers: true
```

Logs decrypted request body and pre-encryption response body at `TRACE` level. Encryption still active on wire. Can be toggled at runtime via `/actuator/env` without restart.

**Production guard:** If `spring.profiles.active` contains `prod` or `production`, this is overridden to `false` and a `WARN` is logged. Not configurable.

**Runtime Actuator bypass (dev/UAT only)**

```
POST /actuator/nexus-shield/bypass
{
  "pattern": "/api/payments/process",
  "ttlSeconds": 300,
  "reason": "Debugging UAT-2041"
}
```

- Disabled by default: requires `nexus.shield.debug.actuator-bypass.enabled: true`
- Bypass auto-expires after TTL — no manual cleanup required
- Every bypassed request emits `AuditEvent` with outcome code `BYPASS_ACTIVE`
- Production profile guard enforced in code, not just documentation

**Startup banner when any debug feature is active:**

```
╔══════════════════════════════════════════════════════════════╗
║  NEXUS-SHIELD: DEBUG MODE ACTIVE                             ║
║  Plaintext payloads will appear in logs.                     ║
║  This must not be enabled in production.                     ║
╚══════════════════════════════════════════════════════════════╝
```

---

## 9. Scopes

| Component | Scope | Lives where |
|---|---|---|
| Master secret | Request | Client memory → server `KeyResolutionFilter` → zeroed immediately |
| `req_key` / `res_key` | Request | `ShieldContext` (ThreadLocal) → cleared in finally block |
| Request IV | Request | Header in, used once for decryption, discarded |
| Response IV | Request | Generated in `EncryptionFilter`, sent in header, discarded |
| `ShieldContext` | Request | ThreadLocal, cleared in `ShieldContextFilter` finally block |
| RSA private key (Vault) | Never in JVM | Stays inside Vault Transit engine boundary |
| RSA private key (local) | Application | JVM memory — dev/test only, blocked in prod |
| RSA public key | Application | Cached, refreshed on `X-Shield-Rotate: true` or TTL expiry |
| Vault/KMS client | Application | Spring singleton, HTTP connection pooled |
| `KeyProvider` bean | Application | Spring singleton |
| `AuditDispatcher` bean | Application | Spring singleton, owns thread pool |

### Critical note on `ShieldContext` cleanup

The `finally` block in `ShieldContextFilter` is the most important cleanup code in the library. If derived keys are not cleared, they sit in a ThreadLocal on a pooled Tomcat thread and become visible to the next request that thread handles. The `finally` block runs unconditionally — this is why it is in `finally` and not in a normal code path.

---

## 10. Full Feature Set by Version

### Core Encryption

| Feature | Version |
|---|---|
| Hybrid payload encryption (RSA-OAEP + AES-GCM + HKDF) | v1 |
| Fresh IV per encryption operation — enforced, non-overridable | v1 |
| HMAC-SHA256 request signing (optional) | v1 |
| Field-level encryption via `@Sensitive` annotation | v1 |
| ECDH-P256 key agreement as alternative to RSA | v2 |
| True zero-knowledge mode — gateway never decrypts | v3 |
| Mutual payload authentication (application-layer mTLS) | v3 |

### Key Management

| Feature | Version |
|---|---|
| Pluggable `KeyProvider` SPI | v1 |
| Local key provider (dev/test only, production blocked) | v1 |
| HashiCorp Vault provider (Transit engine) | v1 |
| Key rotation — dual-key acceptance window | v1 |
| `/nexus-shield/jwk` JWK Set endpoint | v1 |
| AWS KMS provider | v2 |
| Azure Key Vault provider | v2 |
| GCP Cloud KMS provider | v2 |
| Key usage policies (max uses, allowed endpoints, TTL) | v3 |

### Filter Chain

| Feature | Version |
|---|---|
| `ShieldContextFilter` | v1 |
| `KeyResolutionFilter` | v1 |
| `SignatureVerificationFilter` (optional) | v1 |
| `DecryptionFilter` + `DecryptedRequestWrapper` | v1 |
| `EncryptionFilter` + `CapturedResponseWrapper` | v1 |
| `AuditFilter` | v1 |
| WebFlux `WebFilter` parallel implementation | v2 |

### Annotation Model

| Feature | Version |
|---|---|
| `@Shielded` — class or method level | v1 |
| `@Unshielded` — explicit opt-out | v1 |
| `@Sensitive` — field-level encryption | v1 |
| `@ShieldedResponse` — independent response encryption control | v2 |

### Shielding Control

| Feature | Version |
|---|---|
| `nexus.shield.enabled` global kill switch | v1 |
| `nexus.shield.default-mode` (opt-in / opt-out) | v1 |
| `nexus.shield.shielded-patterns` / `unshielded-patterns` | v1 |
| `nexus.shield.debug.log-plaintext` | v1 |
| `nexus.shield.debug.actuator-bypass` with TTL | v1 |
| Production profile safety guards on all debug features | v1 |
| Startup banners on all debug/bypass/disabled states | v1 |

### Audit

| Feature | Version |
|---|---|
| Immutable `AuditEvent` record | v1 |
| `AuditSink` SPI — pluggable, multiple sinks, fan-out | v1 |
| SLF4J sink (default, zero config) | v1 |
| JDBC append-only sink (INSERT only, no UPDATE/DELETE) | v1 |
| Async dispatch — bounded queue, discard policy, never blocks | v1 |
| `SHIELD_DISABLED` and `BYPASS_ACTIVE` audit event codes | v1 |
| Webhook/SIEM sink (Splunk, Datadog, Elastic) | v2 |

### Security Posture

| Feature | Version |
|---|---|
| Algorithm lockdown — server-configured allowed list | v1 |
| Constant-time HMAC comparison | v1 |
| Private key zero-out after use | v1 |
| Typed error codes — no key material in errors or logs | v1 |
| Replay protection — Redis nonce store with TTL | v2 |

### Developer Experience

| Feature | Version |
|---|---|
| Zero-config local startup | v1 |
| `application.yml` IDE autocompletion (spring-configuration-metadata.json) | v1 |
| Startup validation with plain English error messages | v1 |
| Spring Boot `HealthIndicator` | v1 |
| Micrometer metrics | v1 |
| Sample application | v1 |

### Wire Format

| Feature | Version |
|---|---|
| `application/vnd.nexus-shield` content type | v1 |
| Full header schema (locked) | v1 |
| Algorithm suite identifiers NS-1 / NS-2 | v1 / v2 |
| JWK Set on `/nexus-shield/jwk` | v1 |
| Standardised error envelope | v1 |

### Client SDK

| Feature | Version |
|---|---|
| JavaScript/browser SDK (Web Crypto API, zero third-party deps) | v2 |
| Android SDK | v3 |
| iOS SDK | v3 |

---

## 11. Assumptions

**About the consumer**
- Spring Boot 3.x, Java 17 minimum
- Maven primary build tool (Gradle consumes Maven artifacts without issues)
- Consumer handles its own authentication — nexus-shield does payload confidentiality only
- TLS is still required and expected alongside nexus-shield
- In v1, no official client SDK — consuming team implements client-side crypto against the wire format spec

**About the client**
- Uses CSPRNG for all random generation (library cannot enforce this)
- Fetches public key from `/nexus-shield/jwk` before first shielded request
- Caches public key and re-fetches on `X-Shield-Rotate: true` or decryption failure

**About the infrastructure**
- Running Vault instance available for non-local environments
- Vault has Transit secrets engine enabled
- Consuming app has Vault token or AppRole with encrypt/decrypt permissions
- Redis not required for v1
- Vault round-trip latency under 10ms on a well-configured deployment

**About the crypto**
- JVM has standard SunJCE provider supporting AES-256-GCM, RSA-OAEP-SHA256, HMAC-SHA256
- Java 8u161+ or Java 11+ (unrestricted encryption policy by default)
- Payload sizes are API-typical (kilobytes not megabytes) — full body buffering assumed
- Large binary uploads and streaming endpoints are out of scope for v1

**About the development process**
- One primary developer
- Vault available as Testcontainers image for integration tests
- Docker daemon available in CI
- Maven Central OSSRH account and GPG signing keys set up before M7

---

## 12. Constraints

**Hard technical constraints**
- Java 17 minimum — Records, sealed interfaces, pattern matching
- No third-party crypto libraries — `javax.crypto` only (supply chain risk)
- Only exception: `spring-vault-core` for Vault provider
- `nexus-crypto` must have zero Spring dependencies — enforced by Maven dependency declarations
- `nexus-audit` must not depend on `nexus-crypto` or `nexus-shield-core`
- Wire format immutable after first non-snapshot publish

**Security constraints**
- Local `KeyProvider` blocked at startup if production profile detected (startup failure, not warning)
- `log-plaintext` and `actuator-bypass` overridden to disabled in production profiles
- Private key material must not appear in any log output at any log level
- GCM auth tag always 128 bits (16 bytes) — non-configurable
- IV length always 96 bits (12 bytes) — non-configurable

**Operational constraints**
- Library must not own or manage persistent infrastructure
- Must not interfere with Spring Security if present
- Filter order must run after Spring Security's authentication filters
- Must not break Spring Boot Actuator endpoints
- `/actuator/**` in default `unshielded-patterns`

---

## 13. Dependencies

**Compile (always)**
- `spring-boot-starter-web`
- `spring-boot-autoconfigure`

**Optional (activated by classpath presence or configuration)**
- `spring-vault-core` — Vault KeyProvider
- `spring-boot-starter-aop` — `@Sensitive` field-level encryption
- `spring-boot-starter-actuator` — health indicator, Actuator endpoints
- `micrometer-core` — metrics
- `spring-boot-starter-jdbc` — JDBC audit sink
- `jackson-databind` — `@Sensitive` serialization hooks (provided scope)

**Test**
- `spring-boot-starter-test` (JUnit 5, Mockito, MockMvc, AssertJ)
- `testcontainers` with `vault` module
- `testcontainers` with `postgresql` module
- `awaitility` — async audit dispatch testing

**Build**
- `spring-boot-maven-plugin` (sample app only)
- `maven-enforcer-plugin` — Java 17 minimum, no Spring deps in `nexus-crypto`
- `nexus-staging-maven-plugin` — Maven Central publish (M7)
- `maven-gpg-plugin` — artifact signing

**External runtime (infrastructure)**
- HashiCorp Vault 1.11+ (Transit engine, RSA-OAEP-SHA256 support)
- Docker (integration tests only, not runtime)

**Two dependencies to watch**
- `spring-vault-core` has independent release cadence from Spring Boot — BOM must manage version explicitly
- `jackson-databind` `BeanSerializerModifier` / `BeanDeserializerModifier` are internal API that has changed between major versions — must be tested against Jackson 2.14+

---

## 14. Architecture Decisions (ADR Summary)

Full ADR documents to be written in `docs/architecture/decisions/`.

### ADR-001 — Multi-module Maven architecture

**Decision:** Single Maven multi-module mono-repo.

**Why not single module:** No structural enforcement of module boundaries. Users get everything on classpath whether they want it or not. Testing harder.

**Why not multi-repo:** Too much coordination overhead during active development. Split to multi-repo when interfaces are stable and independent versioning is needed.

**Why not Gradle:** Maven-first for ecosystem alignment with target Spring Boot users.

### ADR-002 — Servlet model over Reactive (WebFlux)

**Decision:** Imperative Servlet model, Tomcat, Spring MVC for v1.

**Reason:** nexus-shield is CPU-bound (AES-GCM, RSA-OAEP). Reactive is for I/O-bound workloads. Doing CPU work on Netty event loop threads requires `publishOn(Schedulers.boundedElastic())` — complexity with no benefit. `nexus-crypto` has zero framework dependencies so a `WebFilter` implementation can be added in v2 without changing the crypto engine.

### ADR-003 — RSA-OAEP + AES-GCM + HKDF hybrid scheme

**Decision:** RSA-OAEP-SHA256 for key transport, AES-256-GCM for bulk encryption, HKDF-SHA256 for directional key derivation.

**Why not raw RSA:** Deterministic and malleable. RSA-OAEP is semantically secure.

**Why HKDF:** Produces two mathematically independent keys from one master secret. Prevents directional key correlation. Standard (RFC 5869).

**Why not pre-shared session keys:** Requires server-side state (Redis/KMS). Adds infrastructure dependency. Not stateless.

**Why not ECDH in v1:** Higher client implementation complexity. Forward secrecy not a v1 requirement. Planned for v2 — wire format and `KeyProvider` SPI designed to accommodate it.

### ADR-004 — Opaque algorithm suite identifiers

**Decision:** Short opaque identifiers (`NS-1`, `NS-2`) rather than descriptive algorithm strings.

**Reason:** Prevents algorithm downgrade attacks. Server rejects unknown identifiers before any crypto runs. Algorithm details live in documentation, not headers.

### ADR-005 — `nexus-autoconfigure` split from `nexus-starter`

**Decision:** Two separate modules — autoconfigure with logic, starter as POM-only aggregator.

**Reason:** Advanced users can depend on `nexus-autoconfigure` and exclude specific auto-configurations. Normal users get zero-config via `nexus-starter`. Spring Boot convention — matches how all first-party starters are structured.

---

## 15. Milestone Plan

### M0 — Foundation (Week 1)

**Goal:** Project compiles, CI runs, every module boundary established before business logic.

**Deliverables:**
- GitHub repo with folder structure
- Maven multi-module `pom.xml` scaffold
- Three interfaces in `nexus-common`: `KeyProvider`, `ShieldContext`, `AuditSink`
- `ShieldHeaders` constants class
- CI pipeline: compile + unit tests + checkstyle on every push

**Exit criterion:** `mvn clean install` passes on a clean machine with no local Maven cache.

### M1 — Crypto Engine (Weeks 1–2)

**Goal:** Pure Java crypto engine, fully tested, zero Spring dependencies.

**Deliverables:**
- `HybridEncryptor` — AES-GCM-256, IV prepended to ciphertext, keys zeroed after use
- `KeyEnvelopeProcessor` — RSA-OAEP-SHA256 wrap/unwrap, private key reference zeroed after use
- `HkdfKeyDeriver` — HKDF-SHA256 with locked label constants, pure `javax.crypto`
- `HmacSigner` — constant-time verification via `MessageDigest.isEqual`
- `LocalKeyProvider` — generates RSA key pair on first call, holds in memory, loud `WARN` at startup

**Exit criterion:** 100% line coverage on all `nexus-crypto` classes. Edge cases required: IV uniqueness across 10,000 sequential encryptions, decryption failure on corrupted ciphertext, decryption failure on wrong key, HMAC rejection on single-bit flip, zero-out verification via reflection.

### M2 — Filter Chain (Weeks 2–4)

**Goal:** Spring integration. End-to-end payload encryption working.

**Implementation order within M2:**
1. `ShieldContext` concrete class + ThreadLocal holder + lifecycle management
2. `DecryptedRequestWrapper` and `CapturedResponseWrapper` — tested in isolation
3. Filters 1–6 in order, each with own unit test class
4. `@Shielded` and `@Unshielded` annotations + `ShieldedEndpointInspector`

**Exit criterion:** `@WebMvcTest` — encrypted request decrypts correctly, reaches controller as plain JSON. Unencrypted request to `@Shielded` endpoint returns `400 MISSING_SHIELD_HEADERS` before controller is invoked.

### M3 — Audit (Weeks 4–7, parallel with M4 and M6)

**Deliverables:**
- `AuditEvent` as Java record (immutable, no setters)
- `AuditDispatcher` — bounded queue, discard policy, async `ThreadPoolExecutor`
- `Slf4jAuditSink` — structured key=value or JSON
- `JdbcAuditSink` — INSERT only, schema auto-created optionally

**JDBC schema:**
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

**Exit criterion:** All registered sinks receive every event. Slow sink does not block fast sink. Throwing sink does not prevent other sinks from receiving event.

### M4 — Vault KMS + Key Rotation (Weeks 4–7, parallel with M3 and M6)

**Deliverables:**
- `VaultKeyProvider` using `spring-vault-core` — RSA private key never materialises in JVM
- `KeyRegistry` — current active key ID + set of recently-rotated accepted key IDs
- Dual-key acceptance during rotation window
- `X-Shield-Rotate: true` response header on requests using retiring key
- Testcontainers + Vault integration tests in separate `vault` Maven profile

**Exit criterion:** Integration test — rotate key mid-test, request with old key decrypts successfully + rotation header present, request with new key also succeeds.

### M5 — Developer Experience + Starter (Weeks 7–8)

**Deliverables:**
- All `@AutoConfiguration` classes: `ShieldCryptoAutoConfiguration`, `ShieldFilterAutoConfiguration`, `ShieldAuditAutoConfiguration`, `ShieldVaultAutoConfiguration`
- `spring-configuration-metadata.json` (hand-authored)
- `NexusShieldStartupValidator` — dry-run key resolution on `ApplicationReadyEvent`
- `NexusShieldHealthIndicator`
- Micrometer metrics registration
- `nexus-starter` POM

**Exit criterion:** Brand new Spring Boot project + `nexus-shield-starter` + `nexus.shield.key-provider: local` — starts up, accepts encrypted request, decrypts, encrypts response, writes audit event. Zero additional configuration.

### M6 — Field-Level `@Sensitive` (Weeks 4–7, parallel with M3 and M4)

**Deliverables:**
- Custom `BeanSerializerModifier` and `BeanDeserializerModifier`
- `@Sensitive` annotation
- AOP aspect for controller layer integration
- ThreadLocal `ShieldContext` access from Jackson serializers

**Exit criterion:** `@Sensitive` annotated field arrives as encrypted value, transparently decrypted by Jackson before controller receives it. Same field on response DTO encrypted before leaving controller.

### M7 — Hardening + Release (Weeks 9–10)

**Deliverables:**
- Algorithm lockdown enforcement
- Security review checklist (no secrets in logs, no key material in exceptions)
- Integration test suite (`nexus-shield-integration-tests` module, Testcontainers)
- Sample application (`nexus-shield-sample`)
- README with wire format documentation, quick-start guide, configuration reference
- `CHANGELOG.md`

**Exit criterion:** Integration test suite passes. Sample app works. README allows someone to go from `git clone` to working encrypted endpoint in under 30 minutes.

---

## 16. Timeline and Estimation

### Inputs

- Available time: 15–20 hours per week
- Java crypto (`javax.crypto`): familiar
- Spring Boot internals (filters, autoconfigure): familiar
- HashiCorp Vault: unfamiliar
- Maven multi-module + publishing: familiar
- Spring Boot starter (as opposed to application): partially familiar

### Estimates by milestone

| Milestone | Hours | Cumulative weeks |
|---|---|---|
| M0 — Foundation | 10–12 | Week 1 |
| M1 — Crypto engine | 20–25 | Weeks 1–2 |
| M2 — Filter chain | 25–30 | Weeks 2–4 |
| M3 — Audit (parallel) | 15–18 | Weeks 4–7 |
| M4 — Vault + rotation (parallel) | 25–30 | Weeks 4–7 |
| M6 — @Sensitive (parallel) | 18–22 | Weeks 4–7 |
| M5 — DX + starter | 20–25 | Weeks 7–8 |
| M7 — Hardening + sample | 15–20 | Weeks 9–10 |
| **Total** | **148–182 hrs** | |

### Target timeline

| Scenario | Timeline |
|---|---|
| Optimistic (Vault + starter go smoothly) | 10 weeks |
| Realistic | 12 weeks |
| With buffer (+20%) | 14 weeks |

**Recommended target: 12 weeks from M0 start.**

### Parallel execution

M3, M4, and M6 can all run simultaneously after M2 completes. M5 can start in parallel but only completes after M3, M4, and M6 are done.

### Two most likely milestones to slip

1. **M4** — Vault Testcontainers first-time setup has sharp edges. Budget 8–10 hours just for test infrastructure before writing `VaultKeyProvider`. Mitigation: get one happy-path integration test working, timebox, return to edge cases in M7.

2. **M5** — Autoconfigure conditional bean ordering is subtle. Use `ApplicationContextRunner` for fast feedback loop without full Maven install cycle.

### Resume timeline

- **After M2** — earliest credible addition. Core value proposition works end-to-end.
- **After M5** — sweet spot. Starter autoconfigures, sample app works, looks production-grade.
- **Never wait for M7** to add it to the resume.

---

## 17. Documentation Plan

### In the repo (professional, public)

```
nexus-shield/
├── README.md                      Front door. One sentence, one example, links to docs.
├── CHANGELOG.md
├── CONTRIBUTING.md
└── docs/
    ├── architecture/
    │   ├── overview.md
    │   ├── module-structure.md
    │   ├── crypto-flow.md
    │   ├── filter-chain.md
    │   └── decisions/
    │       ├── ADR-001-multi-module.md
    │       ├── ADR-002-servlet-vs-reactive.md
    │       ├── ADR-003-rsa-oaep-hkdf.md
    │       ├── ADR-004-wire-format.md
    │       └── ADR-005-autoconfigure-split.md
    ├── wire-format.md
    ├── configuration-reference.md
    ├── security-model.md
    ├── getting-started.md
    └── roadmap.md
```

### ADR format (five sections, always)

```markdown
# ADR-00N: [Decision title]
## Status: Accepted / Superseded / Proposed
## Context: What situation required a decision.
## Decision: What was decided. One clear statement.
## Rationale: Why this option. Tradeoffs accepted.
## Consequences: What this makes easier. What it makes harder.
```

### Personal (handwritten notebook)

**Structure:**
```
nexus-shield notebook/
├── Page 1:    Three foundational questions + answers
├── Daily:     Plan / What happened / Tomorrow (every session)
├── Concepts:  One page per concept, in your own words
├── Bugs:      One page per significant bug
├── Decisions: Raw thinking before it becomes an ADR
└── Interview: Questions I could be asked + my answers
```

**The concept note template:**
```
Concept: [name]
What it is (your words, not docs):
Why it works this way:
How nexus-shield uses it:
Gotcha / edge case:
```

**The bug log template:**
```
Bug: [description]
Milestone: [M1/M2/...]
What happened:
Root cause:
Fix:
Learning:
```

**Tool recommendation:** Obsidian (free, local, markdown, linked notes, graph view).

---

## 18. Current Status

### Planning: Complete ✓

Every architectural decision has been made. The wire format is locked. The module structure is defined. The milestone plan is sequenced. The feature set is scoped across v1, v2, and v3. Assumptions, constraints, and dependencies are documented.

### M0: Ready to start

**Task 1 (your action):** Create GitHub repo named `nexus-shield`, public, MIT license, Java `.gitignore`. Create folder structure. Return with GitHub URL.

**Task 2 (Claude generates):** Maven multi-module `pom.xml` scaffold.

**Task 3 (collaborative):** `nexus-common` — `KeyProvider`, `ShieldContext`, `AuditSink` interfaces + `ShieldHeaders` constants.

**Task 4 (Claude generates):** CI pipeline (GitHub Actions).

---

## Context for new chat sessions

If continuing this project in a new Claude conversation, share this document and say:

> "I am building nexus-shield, a Spring Boot starter library for application-layer payload encryption. This document contains the complete planning, architecture decisions, wire format, feature set, and milestone plan. I am currently on [milestone]. Please act as my mentor and technical advisor. I prefer to be pushed toward understanding over being given answers — explain concepts and let me implement, generate boilerplate only when I ask for it specifically."

---

*Document generated from planning session — March 2026*  
*Author: Yash Reddy*  
*Project: nexus-shield*