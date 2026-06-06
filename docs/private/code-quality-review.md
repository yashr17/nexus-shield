# nexus-shield — Code Quality Review

> Generated: 2026-05-28
> Scope: All 42 production Java files across 6 modules.
> Method: 7 parallel sub-agents (one per module group), findings manually consolidated.

---

## Status by Module

| Module | Files Reviewed | Critical | High | Medium | Low |
|---|---|---|---|---|---|
| nexus-common | 9 | 0 | 4 | 6 | 7 |
| nexus-crypto | 3 | 0 | 4 | 4 | 4 |
| nexus-audit | 3 | 0 | 3 | 4 | 4 |
| nexus-shield-core filters | 6 | 1 | 5 | 7 | 8 |
| nexus-shield-core (other) | 6 | 1 | 3 | 5 | 5 |
| nexus-autoconfigure | 9 | 3 | 5 | 4 | 3 |
| nexus-shield-sample | 5 | 0 | 2 | 2 | 4 |

---

## Critical Findings

### C1 — MicrometerAuditSink never receives audit events
**Module:** nexus-autoconfigure
**Files:** `ShieldAuditAutoConfiguration.java`, `ShieldMetricsAutoConfiguration.java`

`AuditDispatcher` collects `List<AuditSink>` beans at creation time in `ShieldAuditAutoConfiguration`. `ShieldMetricsAutoConfiguration` (which creates `MicrometerAuditSink`) is listed after it in the imports file. By the time `AuditDispatcher` is created, `MicrometerAuditSink` does not yet exist. Metrics are silently never populated.

**Fix:** Declare `@AutoConfiguration(after = ShieldMetricsAutoConfiguration.class)` on `ShieldAuditAutoConfiguration`, or inject via `ObjectProvider<AuditSink>`.

---

### C2 — Signature verification fully bypassable
**Module:** nexus-shield-core
**File:** `SignatureVerificationFilter.java:41`

When `signingEnabled=true`, a missing `X-Shield-Sig` header silently passes through instead of returning 400. Any client can skip signature verification entirely by omitting the header.

```java
// CURRENT — silent bypass
if (signature == null) {
    chain.doFilter(request, response);
    return;
}

// CORRECT
if (signature == null) {
    writeError(response, 400, "MISSING_SIGNATURE");
    return;
}
```

---

### C3 — JSON injection from client-controlled `keyId` header
**Module:** nexus-shield-core
**File:** `KeyResolutionFilter.java:65`

`keyId` from `X-Shield-Key-Id` request header is interpolated directly into the JSON error body with no escaping. A header value containing `"` or `\` produces malformed or exploitable JSON.

```java
// CURRENT — injection risk
response.getWriter().write("{\"error\":{\"code\":\"KEY_NOT_FOUND\",\"keyId\":\"" + shieldContext.getKeyId() + "\"}}");

// FIX — omit keyId from error body or escape it
```

---

### C4 — `@ConditionalOnBean` at class level (Spring Boot anti-pattern)
**Module:** nexus-autoconfigure
**Files:** `ShieldActuatorAutoConfiguration.java:12`, `ShieldMetricsAutoConfiguration.java:12`

Spring Boot explicitly documents that `@ConditionalOnBean` at class level in `@AutoConfiguration` is unreliable — the condition is evaluated before dependent beans from other autoconfiguration classes are registered. Move to method level in both files.

---

### C5 — Wrong `@Profile` SpEL syntax
**Module:** nexus-autoconfigure
**File:** `ShieldCryptoAutoConfiguration.java:27`

`@Profile("!(prod | production)")` is incorrect. The pipe character inside a negation group is not reliably portable across Spring versions.

**Fix:** Use `@Profile({"!prod", "!production"})` (array form = AND: must not be prod AND must not be production).

---

## High Findings

### H1 — Non-2xx passthrough drops all response headers
**Module:** nexus-shield-core
**File:** `EncryptionFilter.java:49`

When a non-2xx response passes through unencrypted, `EncryptionFilter` copies the status code and body but discards all response headers (`Content-Type`, `Location`, `WWW-Authenticate`, custom headers) set by the error handler.

**Fix:** Iterate `capturedResponse.getHeaderNames()` and copy all headers before writing the body.

---

### H2 — Success path never sets response status
**Module:** nexus-shield-core
**File:** `EncryptionFilter.java:55–75`

On the 2xx encryption path, `response.setStatus(capturedResponse.getStatus())` is never called. A handler returning 201 Created or 204 No Content will silently produce 200 OK.

---

### H3 — No logger in any of the 6 filters
**Module:** nexus-shield-core
**Files:** All 6 filter classes

Not a single filter has `private static final Logger log = LoggerFactory.getLogger(...)`. The entire security-critical pipeline emits zero log output. Key events (signature failures, key-not-found, decryption failures, bypass decisions) are invisible in production.

---

### H4 — Error-writing pattern duplicated ~15 times
**Module:** nexus-shield-core
**Files:** All 6 filter classes

Every error path in every filter independently hand-codes the same 4-line sequence:
```java
request.setAttribute(ShieldContext.FILTER_STAGE_KEY, ...);
request.setAttribute(ShieldContext.OUTCOME_KEY, ...);
response.setStatus(...);
response.setContentType("application/json");
response.getWriter().write("{\"error\":{\"code\":\"...\"}}")
```

Extract to a package-private `FilterErrorWriter.reject(req, res, stage, outcome, status, code)` utility.

---

### H5 — `java.util.logging` (JUL) instead of SLF4J
**Module:** nexus-autoconfigure, nexus-crypto
**Files:** `NexusShieldStartupValidator.java:4,13`, `LocalKeyProvider.java:12,18`

JUL bypasses Spring Boot's logging configuration (Logback/Log4j2 routing, appenders, formatters). Log output from these classes will not respect the application's log levels or format.

---

### H6 — No `@ConditionalOnMissingBean` on any autoconfig-registered bean
**Module:** nexus-autoconfigure
**Files:** All 6 `@AutoConfiguration` classes

Users cannot override any single bean because the autoconfiguration always wins. Every `@Bean` method in an autoconfiguration class must have `@ConditionalOnMissingBean`.

---

### H7 — No `@ConditionalOnWebApplication(type=SERVLET)` guard
**Module:** nexus-autoconfigure
**Files:** `ShieldFilterAutoConfiguration.java`, `ShieldWebAutoConfiguration.java`

Both classes import `spring-webmvc` types. On a WebFlux-only classpath, they will fail with `ClassNotFoundException` at startup.

---

### H8 — No `@AutoConfiguration(after=...)` ordering declarations
**Module:** nexus-autoconfigure
**Files:** All `@AutoConfiguration` classes

Inter-configuration dependencies are undeclared. `@AutoConfigureAfter` (Spring Boot 2 style) is used in one place; most classes have nothing. Ordering is accidental and fragile.

---

### H9 — HKDF salt hardcoded to all-zeros
**Module:** nexus-crypto
**File:** `ShieldCryptoEngine.java:47–49`

RFC 5869 §2.2 permits all-zero salt only when no salt is available. Hardcoding zeros instead of accepting a caller-supplied salt removes one of HKDF's two design guarantees (PRK entropy mixing).

---

### H10 — `getPublicKey()`/`getPrivateKey()` silently ignore `keyId`
**Module:** nexus-crypto
**File:** `LocalKeyProvider.java:46–53`

Both methods always return the single held key regardless of the requested key ID. An unknown `keyId` silently gets the wrong key instead of throwing `KeyNotFoundException`.

---

### H11 — `encrypted=true` whenever `ShieldContext` exists
**Module:** nexus-shield-core
**File:** `AuditFilter.java:71`

`AuditEvent.encrypted` is set to `true` whenever a `ShieldContext` is present — but a context can exist and still fail (decryption failure, invalid signature). Should be `outcome == ShieldOutcome.SUCCESS`.

---

### H12 — Exception in `finally` block suppresses original exception
**Module:** nexus-shield-core
**File:** `AuditFilter.java:45`

If `buildAuditEvent()` or `dispatch()` throws inside the `finally` block, the original filter-chain exception is suppressed. Wrap the entire `finally` body in its own `try/catch` with a logger.

---

### H13 — No `@ConditionalOnProperty(name="nexus.shield.enabled")` on autoconfiguration
**Module:** nexus-autoconfigure
**Files:** All configuration classes

Beans are created and filters registered even when `nexus.shield.enabled=false`. Filters check at runtime but the beans still exist, consuming resources unnecessarily.

---

## Medium Findings

### M1 — `byte[]` getters return raw references to key material
**Module:** nexus-common
**File:** `ShieldContext.java`

`getRequestKey()`, `getResponseKey()`, `getRequestIv()`, etc. return the internal array reference. Any caller can mutate or zero key material in-place.

**Fix:** Return `Arrays.copyOf(...)` for all key material getters.

---

### M2 — `getContentLength()`/`getContentLengthLong()` not overridden
**Module:** nexus-shield-core
**File:** `DecryptedRequestWrapper.java:62–80`

Reports the encrypted body length to Spring's body readers. Jackson uses `getContentLength()` for buffer sizing — getting the wrong (encrypted) length causes misallocation.

---

### M3 — `@DefaultValue` with no `value` on `shieldedPatterns`
**Module:** nexus-shield-core
**File:** `ShieldProperties.java:13`

`@DefaultValue` with no argument binds empty string `""` to a `List<String>`, producing `[""]` not `[]`.

**Fix:** `@DefaultValue({})`.

---

### M4 — `/nexus-shield/**` missing from default `unshieldedPatterns`
**Module:** nexus-shield-core
**File:** `ShieldProperties.java:14`

In opt-out mode, the JWK endpoint itself gets shielded, breaking all clients before they can fetch the public key.

**Fix:** `@DefaultValue({"/actuator/**", "/nexus-shield/**"})`.

---

### M5 — `defaultMode` accepts arbitrary strings with no validation
**Module:** nexus-shield-core
**File:** `ShieldProperties.java:11`

A typo like `"opt_in"` silently uses the else branch. Add `@Pattern(regexp="opt-in|opt-out")` and `@Validated`.

---

### M6 — Unchecked `(RSAPublicKey)` cast in `PublicKeyController`
**Module:** nexus-shield-core
**File:** `PublicKeyController.java:31`

If the `KeyProvider` returns a non-RSA key, this throws an unhandled `ClassCastException` producing a 500 with stack trace.

---

### M7 — `Cache-Control: public` on JWK endpoint
**Module:** nexus-shield-core
**File:** `PublicKeyController.java:40`

`public` allows CDN caching. Safe default should be `private, max-age=3600`. Max-age is also hardcoded with no property to configure it.

---

### M8 — `dispatch()` blocks the request thread up to 100ms per dropped event
**Module:** nexus-audit
**File:** `AuditDispatcher.java:46–54`

`queue.offer(event, 100, MILLISECONDS)` is not non-blocking. On a saturated queue this imposes a 100ms latency penalty on every request. Use `queue.offer(event)` (no timeout).

---

### M9 — Events silently discarded on `shutdown()`
**Module:** nexus-audit
**File:** `AuditDispatcher.java:75–85`

Queued events are abandoned when workers are interrupted during shutdown. Add a drain loop before `executor.shutdown()`.

---

### M10 — `executor.submit()` future discarded
**Module:** nexus-audit
**File:** `AuditDispatcher.java:41`

Worker death would be invisible. Use `executor.execute()` which routes unchecked exceptions to the uncaught exception handler.

---

### M11 — No `shouldNotFilterErrorDispatch()` override
**Module:** nexus-shield-core
**Files:** All 6 filters

All filters run again on container error dispatch. `AuditFilter` emits a duplicate audit event for every error response. Override `shouldNotFilterErrorDispatch()` to return `true` in `AuditFilter`, `ShieldContextFilter`, and `EncryptionFilter`.

---

### M12 — `resolveHandlerMethod` swallows all exceptions silently
**Module:** nexus-shield-core
**File:** `ShieldContextFilter.java:162–175`

`catch (Exception ignored)` with no log statement. Handler mapping failures are completely invisible.

---

### M13 — `SecretKeySpec` never destroyed after use
**Module:** nexus-crypto
**Files:** `HmacSigner.java`, `ShieldCryptoEngine.java`

All methods that construct a `SecretKeySpec` never call `.destroy()`. Key bytes linger in heap memory until GC. Call `keySpec.destroy()` in a `finally` block.

---

### M14 — IV and key length not validated
**Module:** nexus-crypto
**File:** `ShieldCryptoEngine.java:69,79`

AES-GCM requires exactly a 12-byte IV. Wrong lengths throw a cryptic JCA exception. Add an explicit `IllegalArgumentException` check before `Cipher.init()`.

---

### M15 — `Health.Builder.withException(e)` deprecated in Spring Boot 3.x
**Module:** nexus-autoconfigure
**File:** `NexusShieldHealthIndicator.java:36`

Replace with `.withDetail("error", e.getMessage())`.

---

### M16 — Startup validator crashes if no `KeyProvider` present
**Module:** nexus-autoconfigure
**File:** `ShieldCryptoAutoConfiguration.java:37`

The validator meant to detect missing keys causes `NoSuchBeanDefinitionException` at context startup. Use `@ConditionalOnBean(KeyProvider.class)`.

---

### M17 — Real ephemeral key committed to source
**Module:** nexus-shield-sample
**File:** `ShieldResponseDecryptor.java:14–16`

Ephemeral `resKey`, `resIv`, and ciphertext from an actual run are hardcoded. Replace with placeholder comments.

---

### M18 — Real RSA key modulus hardcoded
**Module:** nexus-shield-sample
**File:** `ShieldRequestBuilder.java:34`

JWK material from the dev server committed verbatim. Replace with a runtime fetch from `GET /nexus-shield/jwk`.

---

### M19 — `ShieldContext.toString()` not overridden
**Module:** nexus-common
**File:** `ShieldContext.java`

A future auto-generated `toString()` could leak `requestKey`/`responseKey` bytes into logs. Provide an explicit `toString()` that omits all key material.

---

### M20 — `KeyProvider` interface has zero documented contract
**Module:** nexus-common
**File:** `KeyProvider.java`

Does `getPublicKey()` return null or throw on unknown key? Is it thread-safe? Can it block? The primary extension point has no contract — every implementor must guess.

---

### M21 — `String.format(LOG_FORMAT, ...)` called unconditionally
**Module:** nexus-audit
**File:** `Slf4jAuditSink.java:20`

Defeats SLF4J's lazy evaluation. Built on every request even when log level is OFF. Use `{}` placeholders directly.

---

## Low Findings

| # | Module | File | Issue |
|---|---|---|---|
| L1 | All | All 42 files | Zero Javadoc on any public class, interface, method, or enum. Blocking quality issue for a library. |
| L2 | nexus-common | `ShieldContext.java` | Not marked `final` — not designed for subclassing. |
| L3 | nexus-common | `ShieldOutcome.java` | `getMessage()` name collides with `Exception.getMessage()`. Rename to `description()`. Add `isError()` and `hasHttpStatus()` helpers. `KEY_PROVIDER_UNAVAILABLE` message leaks `"KMS/Vault"`. |
| L4 | nexus-common | `ShieldHeaders.java` | `SECRET` is misleading for an RSA-encrypted key; rename to `ENC_KEY`. `NONCE`/`MODE` reserved constants published as public API with no `@apiNote`. |
| L5 | nexus-common | `KeyNotFoundException.java` | Missing `(String keyId, Throwable cause)` constructor — root-cause exceptions are discarded. No `ShieldException` base class for catching all shield errors. |
| L6 | nexus-common | `AuditEvent.java` | `Long latencyMs` and `Boolean encrypted` should be primitive `long`/`boolean`. |
| L7 | nexus-crypto | `LocalKeyProvider.java:28` | RSA-2048 below NIST guidance (prefer 3072+). Extract as named constant. |
| L8 | nexus-crypto | `HmacSigner.java:8` | Not marked `final` — a subclass could override `verify()` and break the constant-time guarantee. |
| L9 | nexus-crypto | `ShieldCryptoEngine.java:20` | `resolveKeys` is misleading for a method that decrypts, derives, and mutates context. Rename to `deriveSessionKeys`. |
| L10 | nexus-audit | `AuditDispatcher.java:24` | `threadCounter` is `static` — shared across all instances. Move to instance field. |
| L11 | nexus-audit | `Slf4jAuditSink.java:37–49` | Non-exhaustive `switch` on `ShieldOutcome`. Three trivial private wrapper methods add no value — inline with arrow-case switch. |
| L12 | nexus-shield-core | `PublicKeyController.java:44` | `transformBytes` is an opaque name. Rename to `toBase64UrlUnsigned(BigInteger)`. |
| L13 | nexus-shield-core | `ShieldProperties.java:16–17` | Constants `DEFAULT_MODE_OPT_IN`/`DEFAULT_MODE_OPT_OUT` on a record are unusual. Consider a `ShieldMode` enum. |
| L14 | nexus-shield-core | `CapturedResponseWrapper.java` | `getContentType()` not overridden — returns real response's value, not the captured one. |
| L15 | nexus-shield-core | `DecryptedRequestWrapper.java:35` | `isFinished()` uses `available() == 0` antipattern. Track a boolean flag. |
| L16 | nexus-shield-core | `CapturedResponseWrapper.java:70` | `flushBuffer()` no-op has no comment explaining why. |
| L17 | nexus-autoconfigure | `MicrometerAuditSink.java:26` | `if(condition)` missing space. |
| L18 | nexus-autoconfigure | Two files | Double-space `=  ` in `NexusShieldHealthIndicator.java:21` and `NexusShieldStartupValidator.java:23`. |
| L19 | nexus-shield-sample | `WebConfig.java:34` | Magic number `-1` for filter order. Use `Ordered.HIGHEST_PRECEDENCE + 10`. |
| L20 | nexus-shield-sample | `SampleController.java:20` | JSON key `"Message"` violates camelCase — should be `"message"`. |
| L21 | nexus-shield-sample | `ShieldResponseDecryptor.java:21` | `byte []` with space — should be `byte[]`. |
| L22 | nexus-shield-sample | Both util files | `catch (Exception e) { e.printStackTrace(); }` — use a logger. |

---

## Fix Themes (Suggested Implementation Order)

### Theme 1 — Critical Security Bugs
C2 (signature bypass), C3 (JSON injection)

### Theme 2 — Critical Autoconfiguration Bugs
C1 (metrics ordering), C4 (@ConditionalOnBean at class level), C5 (@Profile syntax), H6 (missing @ConditionalOnMissingBean), H7 (missing @ConditionalOnWebApplication), H8 (missing ordering), H13 (@ConditionalOnProperty for kill switch), M16 (startup validator crash)

### Theme 3 — Loggers (All Filters + JUL → SLF4J)
H3 (no loggers in filters), H5 (JUL in NexusShieldStartupValidator and LocalKeyProvider), M12 (silent exception swallowing in resolveHandlerMethod)

### Theme 4 — Filter Cleanup
H4 (error-writing duplication → FilterErrorWriter), H1 (non-2xx header passthrough), H2 (success path status), H11 (encrypted field logic), H12 (finally block exception), M11 (shouldNotFilterErrorDispatch), C2 (signature bypass — if not already done)

### Theme 5 — Bug Fixes (nexus-common + wrappers)
M1 (ShieldContext byte[] defensive copies), M2 (getContentLength not overridden), M3 (@DefaultValue fix), M4 (unshielded patterns default), M6 (unchecked cast), M19 (toString override), L14 (getContentType override), L15 (isFinished antipattern)

### Theme 6 — Audit Module
M8 (blocking dispatch), M9 (shutdown drain), M10 (submit future), M21 (String.format), L10 (static threadCounter), L11 (switch exhaustiveness)

### Theme 7 — Crypto Module
M13 (SecretKeySpec destroy), M14 (IV/key validation), H10 (LocalKeyProvider keyId check), H9 (HKDF salt), L7 (RSA key size constant), L8 (HmacSigner final), L9 (resolveKeys rename)

### Theme 8 — Common Module API
L3 (ShieldOutcome helpers), L4 (ShieldHeaders rename), L5 (exception hierarchy), L6 (boxed primitives), M20 (KeyProvider contract)

### Theme 9 — Sample Module
M17 (committed key material), M18 (hardcoded JWK), L19–L22 (style fixes)

### Theme 10 — Javadoc
L1 — All 42 files. Every public class, interface, method, enum constant, record component.

---

## Top Recurring Themes

1. **Zero Javadoc** — 42 files, 0 Javadoc blocks. Blocking quality issue for a library.
2. **No loggers in any filter** — entire security pipeline is a black box in production.
3. **Systematic error-writing duplication** — same 4-line pattern ~15 times across filters.
4. **Autoconfiguration anti-patterns** — `@ConditionalOnBean` at class level, no `@ConditionalOnMissingBean`, wrong `@Profile` syntax, no ordering.
5. **Real key material committed to source** — in sample module.
6. **Two security bugs** — signature bypass; JSON injection from untrusted header.
7. **JUL vs SLF4J mismatch** — two library classes bypass Spring Boot's logging.
