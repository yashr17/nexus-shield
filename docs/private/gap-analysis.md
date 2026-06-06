# nexus-shield — Gap Analysis

> Generated: 2026-05-06  
> Scope: All 6 modules audited against `project_doc.md` and the wire format spec.  
> Method: One sub-agent per module, findings manually reviewed and consolidated.

---

## Status by Module

| Module | Status | Notes |
|---|---|---|
| nexus-common | Clean | Spec-complete |
| nexus-crypto | Gaps | LocalKeyProvider missing (critical), HmacSigner missing, prk leak |
| nexus-audit | Upstream gap | 4 AuditEvent fields missing; sinks themselves are correct |
| nexus-shield-core | Gaps | Annotations missing, OUTCOME_KEY paths incomplete, header buffering |
| nexus-autoconfigure | Gaps | LocalKeyProvider not wired; M5 items not yet built |
| nexus-starter | Clean | Correct POM-only aggregator |

---

## nexus-common

**Result: No gaps.**

All 9 contracts are present and correct:
- `KeyProvider`, `AuditSink`, `AuditEvent`, `FilterStage`, `ShieldOutcome`, `ShieldHeaders`, `ShieldContext`, `KeyNotFoundException`, `ShieldCryptoException`
- All 13 `ShieldOutcome` values present with correct HTTP status codes
- `CURRENT_VERSION = "1"` (not `"v1"`)
- `ShieldContext.OUTCOME_KEY = "SHIELD_OUTCOME"` present
- `AuditEvent.httpStatus` is `Integer` (nullable) — correct
- Both exceptions have `serialVersionUID`

---

## nexus-crypto

### Gaps

| # | Issue | Severity | Notes |
|---|---|---|---|
| 1 | `LocalKeyProvider` missing entirely | **Critical** | App cannot start without a consumer-provided `KeyProvider` bean. Must generate RSA key pair in memory, emit loud WARN at startup, fail fast if production profile detected. |
| 2 | `HmacSigner` missing entirely | **High** | Constant-time HMAC-SHA256 verification via `MessageDigest.isEqual`. Required before `SignatureVerificationFilter` (order 3) can be built. |
| 3 | `prk` byte array not zeroed after HKDF expansion | **Medium** | Intermediate key material leak. `Arrays.fill(prk, (byte) 0)` needed after `hkdfExpand` returns. |

### Design Divergences (documented, not bugs)

These reflect implementation decisions that differ from the spec's described API shape. They are intentional and will be documented in ADRs as the gaps are resolved.

- **`resolveKeys` signature**: Implemented as `resolveKeys(byte[] wrappedSecret, PrivateKey privateKey, ShieldContext context)`. Spec describes `resolveKeys(String wrappedSecret, String keyId)` with internal `KeyProvider` lookup. The current design pushes `KeyProvider` resolution to `KeyResolutionFilter` (caller supplies the key). Decision pending formal documentation.
- **`encrypt` signature**: Implemented as `encrypt(byte[] plaintext, byte[] key, byte[] iv)` — caller supplies the IV. Spec describes `encrypt(byte[] plaintext, byte[] key)` with internal fresh-IV generation and dual return (ciphertext + IV). Current design puts IV generation responsibility on `EncryptionFilter`.

### Not present but acceptable

`HybridEncryptor`, `KeyEnvelopeProcessor`, `HkdfKeyDeriver` — M1 spec listed these as separate classes. Their logic is inlined in `ShieldCryptoEngine`. No correctness impact; purely a structural difference.

---

## nexus-audit

### ~~Root cause is upstream in nexus-common~~ **DONE**

Added 4 fields to `AuditEvent`: `algorithmId`, `clientFp`, `encrypted` (Boolean), `latencyMs` (Long). `requestReceivedAt` added to `ShieldContext`, set at the top of `ShieldContextFilter.doFilterInternal`, used by `AuditFilter` to compute full end-to-end shield latency. `JdbcAuditSink` INSERT and `Slf4jAuditSink` LOG_FORMAT both updated to include all 4 fields.

---

## nexus-shield-core

### Gaps

| # | Issue | Severity | Notes |
|---|---|---|---|
| 1 | `@Shielded` annotation missing entirely | ~~**High**~~ **DONE** | Added to `com.nexus.shield.core.annotation` with `@Target`, `@Retention(RUNTIME)`, `@Documented`. |
| 2 | `@Unshielded` annotation missing entirely | ~~**High**~~ **DONE** | Added to `com.nexus.shield.core.annotation` with `@Target`, `@Retention(RUNTIME)`, `@Documented`. |
| 3 | Annotation inspection missing in `ShieldContextFilter` | ~~**High**~~ **DONE** | `resolveHandlerMethod` + `hasAnnotation` helper added. `List<HandlerMapping>` injected via constructor. Full 5-layer shielding model implemented. |
| ~~4~~ | ~~`OUTCOME_KEY` not stamped on `SHIELD_DISABLED` path~~ | **DONE** | `ShieldContextFilter` line 51 stamps `SHIELD_DISABLED` explicitly before `chain.doFilter`. `AuditFilter` reads attribute directly. |
| ~~5~~ | ~~`OUTCOME_KEY` not stamped on `BYPASS_ACTIVE` path~~ | **DONE** | All three bypass paths (unshielded pattern, `@Unshielded`, opt-in default) explicitly stamp `BYPASS_ACTIVE` before `chain.doFilter`. Verified in `ShieldContextFilter` lines 59, 71, 84. |
| 6 | `CapturedResponseWrapper` does not override header-setting methods | **Medium** | `setHeader`, `addHeader`, `setContentType`, `setStatus` are not overridden. On non-2xx pass-through, downstream response headers written by the controller go directly to the real response unmodified — this is actually fine. But `Content-Type` and other headers set before the body are not re-settable by `EncryptionFilter` on the 2xx path. Worth revisiting when testing end-to-end. |
| ~~7~~ | ~~`ShieldCryptoException` not split by cause in `KeyResolutionFilter`~~ | **DONE** | Split into three sequential try blocks: base64 decode → `MALFORMED_SECRET`, `keyProvider.getPrivateKey()` → `KEY_PROVIDER_UNAVAILABLE`, `cryptoEngine.resolveKeys()` → `INTERNAL_ERROR`. `KEY_NOT_FOUND` response body now includes `keyId` field. |
| — | `SignatureVerificationFilter` missing | **Known deferred** | Order 3 gap is intentional. Requires `HmacSigner` in nexus-crypto first. |

### False positive (agent error, corrected)

The sub-agent flagged "no filter ordering declared in nexus-shield-core" as Critical. This is incorrect — filter ordering is set via `FilterRegistrationBean.setOrder()` in `ShieldFilterAutoConfiguration` (nexus-autoconfigure). Filters extending `OncePerRequestFilter` do not implement `Ordered` by design. No action needed.

---

## nexus-autoconfigure

### Gaps

| # | Issue | Severity | Notes |
|---|---|---|---|
| 1 | `LocalKeyProvider` not wired with `@ConditionalOnMissingBean(KeyProvider.class)` | ~~**Critical**~~ **DONE** | Wired in `ShieldCryptoAutoConfiguration` with `@ConditionalOnMissingBean(KeyProvider.class)` + `@Profile("!(prod \| production)")`. |
| 2 | `ShieldVaultAutoConfiguration` missing | M4 scope | Expected. Requires `VaultKeyProvider` in nexus-crypto first. |
| ~~3~~ | ~~`NexusShieldStartupValidator` missing~~ | **DONE** | Wired as `@Bean` in `ShieldCryptoAutoConfiguration`. On `ApplicationReadyEvent`: calls `getActiveKeyIds()`, then `getPublicKey()` + `getPrivateKey()` for first ID. Empty list or any exception → `IllegalStateException` with descriptive message, aborting startup. |
| ~~4~~ | ~~`NexusShieldHealthIndicator` missing~~ | **DONE** | New `ShieldActuatorAutoConfiguration` with `@ConditionalOnClass(name="...HealthIndicator")` + `@ConditionalOnBean(KeyProvider.class)`. `health()` calls `getActiveKeyIds()` + `getPublicKey()` — `Health.up()` with `activeKeys` count on success, `Health.down()` with reason + exception on failure. Registered in `AutoConfiguration.imports`. |
| ~~5~~ | ~~Micrometer metrics missing~~ | **DONE** | `AuditFilter` accepts nullable `MeterRegistry` (third constructor param). `ShieldFilterAutoConfiguration` uses `ObjectProvider<MeterRegistry>.getIfAvailable()`. After each request: counter `nexus.shield.requests` tagged `outcome`, timer `nexus.shield.request.duration` tagged `outcome` (recorded only when `latencyMs` non-null). `micrometer-core` added as `optional` to nexus-shield-core POM. |

### False positive (agent error, corrected)

The sub-agent flagged `AutoConfiguration.imports` as missing. The file exists at:
```
src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports
```
All three autoconfigure classes are registered. This was confirmed by directory listing.

---

## nexus-starter

**Result: No gaps.**

Correct POM-only aggregator. Dependencies: `nexus-autoconfigure` + `spring-boot-starter-web`. Zero Java source files. Packaging: `pom`.

---

## Priority Order for Next Work

| Priority | What | Module(s) |
|---|---|---|
| ~~1~~ | ~~`LocalKeyProvider` — in-memory RSA key pair, WARN at startup, prod-blocked~~ | ~~nexus-crypto~~ | **DONE** |
| ~~2~~ | ~~Wire `LocalKeyProvider` with `@ConditionalOnMissingBean(KeyProvider.class)`~~ | ~~nexus-autoconfigure~~ | **DONE** |
| ~~3~~ | ~~`@Shielded` / `@Unshielded` annotations + inspection in `ShieldContextFilter`~~ | ~~nexus-shield-core~~ | **DONE** |
| ~~4~~ | ~~Add 4 missing fields to `AuditEvent`, cascade to both sinks and `AuditFilter`~~ | ~~nexus-common → nexus-audit~~ | **DONE** |
| ~~5~~ | ~~Stamp `OUTCOME_KEY` on `SHIELD_DISABLED` and `BYPASS_ACTIVE` paths~~ | ~~nexus-shield-core~~ | **DONE** |
| ~~6~~ | ~~Zero `prk` after HKDF expansion~~ | ~~nexus-crypto~~ | **DONE** |
| ~~7~~ | ~~`HmacSigner` + `SignatureVerificationFilter`~~ | ~~nexus-crypto → nexus-shield-core~~ | **DONE** — `HmacSigner` with constant-time `MessageDigest.isEqual` verify. `SignatureVerificationFilter` at order 3 with `cipherBody` caching on `ShieldContext` to prevent stream exhaustion in `DecryptionFilter`. |
| ~~8~~ | ~~`CapturedResponseWrapper` header handling review~~ | ~~nexus-shield-core~~ | **DONE** — overrode `setContentLength`/`setContentLengthLong` as no-ops to prevent plaintext Content-Length from corrupting the encrypted response. |
| ~~9~~ | ~~M5 items: startup validator, health indicator, metrics~~ | ~~nexus-autoconfigure~~ | **DONE** |
| 10 | JavaScript/TypeScript client SDK — implements the client side of the NS-1 protocol (JWK fetch, HKDF derivation, AES-GCM encrypt/decrypt, RSA-OAEP wrap). `ShieldRequestBuilder` and `ShieldResponseDecryptor` Java tools serve as the reference implementation. | new module: `nexus-shield-js` or separate repo |

Priorities 1 and 2 were the immediate blockers — nothing starts without a `KeyProvider`.

---

## Wire Format Changes — DONE and verified

> Implemented and verified via `EncryptedEchoTest` (full round-trip passing). `project_doc.md` Section 5 updated 2026-05-07.

| # | Change | Status |
|---|---|---|
| ~~1~~ | ~~Request and response body encoding changed from **raw binary** to **base64-encoded ciphertext**~~ | **DONE** |
| ~~2~~ | ~~New required header **`X-Shield-Content-Type`** added — carries the inner content type (e.g. `application/json`). Absent on a shielded request = `400 MISSING_SHIELD_HEADERS`~~ | **DONE** |
| ~~3~~ | ~~`Content-Type: application/vnd.nexus-shield` remains on both request and response — inner type is carried by `X-Shield-Content-Type`, not the outer Content-Type~~ | **DONE** |

---

## Open Gaps — post wire format implementation

| # | Issue | Severity | Notes |
|---|---|---|---|
| ~~1~~ | ~~`Content-Type: application/vnd.nexus-shield` not validated on inbound requests~~ | **DONE** | Added `request.getContentType().startsWith(ShieldHeaders.NS_CONTENT_TYPE)` check in `initializeShieldContext()` alongside the six X-Shield-* header validations. Missing or wrong Content-Type → `400 MISSING_SHIELD_HEADERS`. |

---

## Bugs found during sample app + integration test work

| # | Bug | Fix |
|---|---|---|
| 1 | `DecryptedRequestWrapper` did not override `getHeaders(String name)` — Spring MVC builds `HttpHeaders` from `getHeaders()` (plural), so `getHeader()` (singular) override had no effect. Controller received `Content-Type: application/vnd.nexus-shield` → 415. | Added `getHeaders(String name)` override alongside `getHeader()` and `getContentType()`. |
| 2 | `CapturedResponseWrapper` did not override `flushBuffer()` — Spring MVC calls `flushBuffer()` after writing the response body, which committed the real response with Spring's headers before `EncryptionFilter` could set `X-Shield-IV` and `Content-Type: application/vnd.nexus-shield`. Headers were silently dropped by Tomcat. | Added `flushBuffer()` as a no-op. Body was already encrypted correctly; only the headers were lost. |

---

## Post-code-quality-review completions

> Completed: 2026-06-02. All 10 code-quality review themes were done first; these three items followed.

### ~~H1 / H2 — EncryptionFilter status and Content-Type passthrough~~ DONE

`CapturedResponseWrapper` passes non-Content-Type response headers through to the real response via `super.setHeader/addHeader()` — this was already correct. Two residual bugs remained:

- **H1:** On the non-2xx path, `Content-Type` was captured in `capturedContentType` but never restored on the real response. Fixed: `response.setContentType(capturedContentType)` added before writing the non-2xx body.
- **H2:** On the 2xx path, `response.setStatus(capturedResponse.getStatus())` was never called. Since `setStatus` passes through via `HttpServletResponseWrapper` delegation the bug only manifested for 201/204 — fixed by adding an explicit call before writing headers.

### ~~Algorithm lockdown — `nexus.shield.allowed-algorithms`~~ DONE

Added `allowedAlgorithms` (default `["NS-1"]`) to `ShieldProperties`. Two-stage check in `ShieldContextFilter.initializeShieldContext()`:
1. `KNOWN_ALGORITHMS` (`Set.of(NS-1, NS-2)`) → `UNSUPPORTED_ALGORITHM` if not present
2. `shieldProperties.allowedAlgorithms()` → `ALGORITHM_NOT_PERMITTED` if not listed

The caller in `doFilterInternal` was also fixed: it previously always wrote `MISSING_SHIELD_HEADERS` regardless of the actual outcome. Now reads the outcome attribute and uses `outcome.name()` as the error code — correctly reports `MALFORMED_IV`, `UNSUPPORTED_ALGORITHM`, and `ALGORITHM_NOT_PERMITTED` in error responses.

Two new tests added to `ShieldContextFilterTest`. Eleven existing test constructors updated for the new record parameter.

### ~~`spring-configuration-metadata.json`~~ DONE

Hand-authored at `nexus-autoconfigure/src/main/resources/META-INF/spring-configuration-metadata.json`. The annotation processor (`spring-boot-configuration-processor`) lives in `nexus-autoconfigure` but `ShieldProperties` is in `nexus-shield-core` — cross-module source introspection is not supported, so auto-generation produces nothing. The hand-authored file covers all properties with descriptions, types, defaults, and enum-value hints for `default-mode` and `allowed-algorithms`. Updated alongside the debug properties below.

### ~~Debug features — `nexus.shield.debug.*`~~ DONE

**New classes:**

| Class | Module | Role |
|---|---|---|
| `ShieldDebugProperties` | nexus-shield-core | `@ConfigurationProperties(prefix = "nexus.shield.debug")` — `logPlaintext`, `actuatorBypassEnabled` |
| `ShieldBypassRegistry` | nexus-shield-core | TTL-based bypass registry: `ConcurrentHashMap<String, Instant>` + `AntPathMatcher`; `addBypass` / `isBypassed` / `activeEntries` |
| `NexusShieldBypassEndpoint` | nexus-autoconfigure | `@Endpoint(id = "nexus-shield-bypass")` — `@ReadOperation` (list) + `@WriteOperation` (add) |
| `NexusShieldDebugGuard` | nexus-autoconfigure | `ApplicationListener<ApplicationReadyEvent>` — startup banners for disabled/debug-active/prod-suppressed states |

**Modified classes (filter layer):**

| Class | Change |
|---|---|
| `DecryptionFilter` | Added `boolean logPlaintext` field; overloaded constructor (1-arg kept for tests). TRACE log after decryption when enabled. |
| `EncryptionFilter` | Same pattern. TRACE log of plaintext response body before encryption. |
| `ShieldContextFilter` | Added `ShieldBypassRegistry bypassRegistry` field (nullable); overloaded constructor (2-arg kept for tests). Registry checked after `unshielded-patterns`, before `shielded-patterns`. |

**Production guard design:** Production profile check (`environment.matchesProfiles("prod", "production")`) runs once at bean-creation time in `ShieldFilterAutoConfiguration`, not per-request. The effective `boolean logPlaintext` is computed there and passed to the filter constructors. This keeps `nexus-shield-core` free of `Environment` as a dependency.

**Autoconfigure wiring:**

- `ShieldCryptoAutoConfiguration` — added `@EnableConfigurationProperties(ShieldDebugProperties.class)` + `NexusShieldDebugGuard` bean
- `ShieldFilterAutoConfiguration` — `decryptionFilter` and `encryptionFilter` now accept `ShieldDebugProperties` + `Environment` and compute effective debug settings; `shieldContextFilter` accepts `ObjectProvider<ShieldBypassRegistry>` and passes `.getIfAvailable()` to the constructor
- `ShieldActuatorAutoConfiguration` — `ShieldBypassRegistry` registered conditionally on `nexus.shield.debug.actuator-bypass-enabled=true`; `NexusShieldBypassEndpoint` registered conditionally on `ShieldBypassRegistry` bean presence

**Also fixed (opportunistic):** `NexusShieldStartupValidator` was using `java.util.logging` (JUL) — replaced with SLF4J `LoggerFactory` so log output respects Spring Boot's logging configuration. This was H5 from the code-quality review.
