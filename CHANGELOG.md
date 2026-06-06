# Changelog

All notable changes to nexus-shield will be documented here.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.0.0/). nexus-shield uses [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [Unreleased] — 0.1.0-SNAPSHOT

### Added

**Core protocol (NS-1)**
- RSA-OAEP-SHA256 (2048-bit) key transport — `ShieldCryptoEngine.resolveKeys`
- HKDF-SHA256 key derivation with directional labels (`nexus-shield-req-v1`, `nexus-shield-res-v1`)
- AES-256-GCM request body decryption — `DecryptionFilter`
- AES-256-GCM response body encryption with fresh per-response IV — `EncryptionFilter`
- base64url body encoding (request and response)
- Key material zeroing — master secret and PRK zeroed immediately after derivation

**Filter chain**
- `ShieldContextFilter` — header validation, shielding decision (patterns → annotations → default-mode), `ShieldContext` lifecycle
- `KeyResolutionFilter` — three-stage error handling (base64 decode, key lookup, crypto) with distinct HTTP status codes per failure
- `SignatureVerificationFilter` — optional HMAC-SHA256 signature verification with constant-time `MessageDigest.isEqual` comparison
- `DecryptionFilter` — AES-GCM decrypt, `DecryptedRequestWrapper` with transparent `Content-Type` rewriting
- `EncryptionFilter` — `CapturedResponseWrapper` body buffering, 2xx-only encryption, response header stamping
- `AuditFilter` — outermost filter, unconditional `AuditEvent` dispatch in `finally` block

**Annotation model**
- `@Shielded` — class or method level, requires encrypted request
- `@Unshielded` — class or method level, explicit bypass

**Key management**
- `KeyProvider` SPI — pluggable KMS integration contract
- `LocalKeyProvider` — in-memory RSA-2048 key pair, production-blocked (`prod`/`production` profiles)
- `/nexus-shield/jwk` JWK Set endpoint — RSA public key served as RFC 7517 JWK Set

**Audit system**
- `AuditEvent` — immutable Java record with 13 fields including `latencyMs`, `encrypted`, `algorithmId`, `filterStage`
- `AuditDispatcher` — async bounded-queue fan-out, discard policy, never blocks request thread
- `Slf4jAuditSink` — structured log per event, zero config
- `JdbcAuditSink` — append-only INSERT, `nexus_audit_log` schema auto-created on startup

**Spring Boot autoconfiguration**
- `ShieldCryptoAutoConfiguration` — crypto engine, key provider, HMAC signer, startup validator
- `ShieldFilterAutoConfiguration` — all six filter `FilterRegistrationBean`s at correct orders
- `ShieldAuditAutoConfiguration` — audit dispatcher and sinks with datasource conditional
- `ShieldWebAutoConfiguration` — JWK controller
- `ShieldActuatorAutoConfiguration` — health indicator (conditional on Actuator classpath)
- `ShieldMetricsAutoConfiguration` — Micrometer counter and timer via `AuditSink` (conditional on Micrometer classpath)

**Observability**
- `NexusShieldHealthIndicator` — `UP`/`DOWN`/`OUT_OF_SERVICE` based on `KeyProvider` reachability
- Micrometer metrics — `nexus.shield.requests` counter and `nexus.shield.request.duration` timer, both tagged with `outcome`
- `NexusShieldStartupValidator` — fails fast on `ApplicationReadyEvent` if `KeyProvider` is unreachable or returns no keys

**Configuration**
- `nexus.shield.enabled` — global kill switch
- `nexus.shield.default-mode` — `opt-in` / `opt-out`
- `nexus.shield.shielded-patterns` / `unshielded-patterns` — Ant path patterns
- `nexus.shield.signing-enabled` — HMAC signature enforcement

**Sample application**
- `nexus-shield-sample` — reference Spring Boot application with `@Shielded` echo endpoint and `@Unshielded` public endpoint

---

## Version policy

- **0.x.y-SNAPSHOT** — pre-release, wire format may change, no API stability guarantees
- **0.1.0** — first release, wire format locked, public API stable within minor versions
- **1.0.0** — Maven Central release, full semantic versioning guarantees
