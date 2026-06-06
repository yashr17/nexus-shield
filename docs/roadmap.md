# Roadmap

---

## v1 — Current (0.1.0-SNAPSHOT)

Core encryption library for Spring MVC / Tomcat. Fully functional for development and testing with `LocalKeyProvider`.

### Complete

- NS-1 protocol: RSA-OAEP-2048 + AES-256-GCM + HKDF-SHA256
- Six-filter Servlet pipeline (ShieldContext → KeyResolution → SignatureVerification → Decryption → Encryption → Audit)
- `@Shielded` / `@Unshielded` annotation model
- Pattern-based shielding configuration (`shielded-patterns`, `unshielded-patterns`)
- `opt-in` / `opt-out` default mode
- `LocalKeyProvider` — in-memory RSA key pair, production-blocked
- Pluggable `KeyProvider` SPI — bring your own KMS
- Pluggable `AuditSink` SPI with async fan-out dispatch
- SLF4J audit sink (default, zero config)
- JDBC audit sink (append-only, auto-schema)
- Spring Boot autoconfiguration with conditional bean wiring
- `NexusShieldHealthIndicator` (Actuator)
- Micrometer metrics (`nexus.shield.requests`, `nexus.shield.request.duration`)
- Startup validator — fails fast on misconfigured `KeyProvider`
- `/nexus-shield/jwk` JWK Set endpoint
- Optional HMAC-SHA256 request signing with constant-time verification
- Sample application

### Planned for v1 release

- HashiCorp Vault `KeyProvider` (Transit engine, RSA-OAEP-SHA256)
- Key rotation — dual-key acceptance window, `X-Shield-Rotate: true` response header
- `spring-configuration-metadata.json` — IDE autocompletion for `nexus.shield.*` properties
- Test suite — unit and integration tests with Testcontainers (Vault, PostgreSQL)
- Maven Central publication

---

## v2

- **ECDH-P256 key agreement (NS-2)** — forward secrecy per request. Eliminates the RSA key transport step; both parties derive the master secret from an ephemeral ECDH exchange. Client complexity is higher but per-request overhead drops from ~200µs RSA to ~20µs ECDH.
- **WebFlux `WebFilter` implementation** — parallel reactive filter chain using the same `nexus-crypto` engine. The crypto module's zero-Spring-dependency design was specifically chosen to enable this without rewriting the crypto layer.
- **Replay protection** — Redis nonce store with configurable TTL. `X-Shield-Nonce` header (currently reserved) becomes enforced. Each ciphertext can only be successfully decrypted once.
- **AWS KMS `KeyProvider`**
- **Azure Key Vault `KeyProvider`**
- **GCP Cloud KMS `KeyProvider`**
- **Webhook/SIEM audit sink** — Splunk, Datadog, Elastic compatible

---

## v3

- **Zero-knowledge mode** — gateway-level proxying where the gateway forwards the encrypted payload without ever decrypting it. The `X-Shield-Mode` header (currently reserved) signals this mode. Requires client-side key management.
- **Mutual payload authentication** — application-layer equivalent of mTLS, where both client and server authenticate via payload signatures rather than certificates.
- **Field-level `@Sensitive` encryption** — encrypt individual DTO fields rather than the entire payload. Implemented as a Jackson `BeanSerializerModifier` / `BeanDeserializerModifier` pair, operating after whole-payload decryption. Useful when mixing sensitive and non-sensitive fields in the same request body.
- **Android SDK**
- **iOS SDK**
- **Key usage policies** — max uses per key, allowed endpoint patterns per key, key TTL

---

## What is not planned

- **Replacing TLS** — nexus-shield complements TLS, it does not replace it. TLS provides server authentication and protects metadata (paths, methods, headers). nexus-shield protects payload content after TLS terminates.
- **Authentication or authorisation** — nexus-shield does payload confidentiality only. Authentication, JWT validation, and authorisation are intentionally out of scope. Use Spring Security alongside nexus-shield.
- **Streaming / chunked payloads** — the current implementation buffers the full request and response body. Large binary uploads and streaming endpoints are out of scope for v1 and v2.
- **Rate limiting, circuit breaking, routing** — these are gateway concerns solved by Kong, AWS API Gateway, and similar. nexus-shield is a library, not a gateway.
