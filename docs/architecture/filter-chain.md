# Filter Chain

nexus-shield operates as a chain of six Servlet filters registered via `FilterRegistrationBean`. This document describes each filter's responsibility, the data it reads and writes, its failure modes, and the ordering rationale.

---

## Why Servlet filters

The filter chain runs at the Servlet container level — before Spring MVC's `DispatcherServlet`. This means:

- Requests that fail header validation or decryption never reach a controller
- Encryption and decryption are completely transparent to business logic
- The chain runs for all matching URL patterns, regardless of which controller handles the request

### Why not Spring MVC interceptors or AOP

`HandlerInterceptor` (Spring MVC) and AOP advice run inside the `DispatcherServlet` — after request body has been read and partially processed. At that stage, replacing the request body with a decrypted version is not cleanly possible. The Servlet filter layer has full control over both the request and response streams before Spring MVC sees them.

### Why Servlet over WebFlux

nexus-shield's cryptographic operations are CPU-bound (AES-GCM, RSA-OAEP). WebFlux is designed for I/O-bound workloads. Performing blocking crypto on Netty's event loop would require `publishOn(Schedulers.boundedElastic())`, adding complexity with no throughput benefit. A WebFlux `WebFilter` implementation using the same `nexus-crypto` engine is planned for v2.

---

## Filter ordering

| Order | Filter | Responsibility |
|---|---|---|
| -1 | `CorsFilter` (sample app) | CORS headers on all responses including filter-level errors |
| 0 | `AuditFilter` | Outermost wrapper — emits audit event on every request |
| 1 | `ShieldContextFilter` | Header validation, shielding decision, `ShieldContext` init |
| 2 | `KeyResolutionFilter` | RSA-OAEP unwrap, HKDF derivation |
| 3 | `SignatureVerificationFilter` | Optional HMAC verification |
| 4 | `DecryptionFilter` | AES-GCM request decryption |
| 5 | `EncryptionFilter` | AES-GCM response encryption |

The CORS filter at -1 is critical — it must run before all shield filters so that error responses (returned directly from filters at orders 1–4) carry `Access-Control-Allow-Origin` headers. A `WebMvcConfigurer` CORS configuration only covers responses that reach Spring MVC — filter-level error responses bypass it entirely.

---

## Filter 0 — `AuditFilter`

**Order:** 0 (outermost)

**Reads:** `ShieldContext` from request attributes (may be null for unshielded requests), `ShieldOutcome` attribute, `FilterStage` attribute.

**Writes:** `AuditEvent` to `AuditDispatcher`.

**Behaviour:**

```java
try {
    chain.doFilter(request, response);
} catch (Exception e) {
    exceptionType = e.getClass().getName();
    throw e;
} finally {
    auditDispatcher.dispatch(buildAuditEvent(...));
}
```

The `finally` block runs unconditionally — whether the request succeeded, was rejected by an inner filter, or threw an exception. This is the only filter that must be outermost. The audit record always captures the final HTTP status code and the outcome that was set by whichever inner filter handled the request.

**Failure modes:** None that affect the request. A failed `dispatch` call logs a warning and is swallowed. The audit system never fails the request.

---

## Filter 1 — `ShieldContextFilter`

**Order:** 1

**Reads:** All `X-Shield-*` request headers, `Content-Type`.

**Writes:** `ShieldContext` to request attribute `SHIELD_CONTEXT`. `ShieldOutcome` to `SHIELD_OUTCOME` on bypass or error paths.

**Shielding decision (in order):**

```
1. nexus.shield.enabled = false?          → SHIELD_DISABLED, pass through
2. Path matches unshielded-patterns?      → BYPASS_ACTIVE, pass through
3. Path matches shielded-patterns?        → shield
4. Handler @Unshielded?                   → BYPASS_ACTIVE, pass through
5. Handler @Shielded?                     → shield
6. default-mode = opt-out?                → shield
7. default-mode = opt-in (default)?       → BYPASS_ACTIVE, pass through
```

When shielding: validates that all seven required headers are present and `Content-Type` starts with `application/vnd.nexus-shield`. Base64url-decodes `X-Shield-IV` and verifies it is exactly 12 bytes. Builds and stores `ShieldContext`.

**Failure modes:**

| Failure | Response |
|---|---|
| Any required header missing | `400` `MISSING_SHIELD_HEADERS` |
| `X-Shield-IV` not valid base64url | `400` `MISSING_SHIELD_HEADERS` |
| `X-Shield-IV` decoded length ≠ 12 | `400` `MISSING_SHIELD_HEADERS` |

**Cleanup:** `ShieldContext` is removed from request attributes in a `finally` block, unconditionally after the full chain returns. This prevents derived key material from leaking to subsequent requests on the same pooled Tomcat thread.

---

## Filter 2 — `KeyResolutionFilter`

**Order:** 2

**Reads:** `X-Shield-Secret` header, `ShieldContext` (for key ID). `ShieldContext = null` → immediate `chain.doFilter`, no-op.

**Writes:** `req_key` and `res_key` to `ShieldContext`.

**Operations (three sequential try blocks):**

```
Block 1: base64url-decode(X-Shield-Secret)
         ├── OK  → masterSecretBytes (256 bytes)
         └── fail → 400 MALFORMED_SECRET

Block 2: keyProvider.getPrivateKey(keyId)
         ├── OK        → privateKey
         ├── KeyNotFoundException → 404 KEY_NOT_FOUND (includes keyId in body)
         └── ShieldCryptoException → 503 KEY_PROVIDER_UNAVAILABLE + Retry-After: 30

Block 3: cryptoEngine.resolveKeys(masterSecretBytes, privateKey, shieldContext)
         ├── OK  → req_key, res_key stored in ShieldContext; master_secret zeroed
         └── ShieldCryptoException → 500 INTERNAL_ERROR
```

Separating into three blocks ensures each failure mode maps to the correct HTTP status and error code. A single catch block would conflate KMS unavailability (503, transient) with crypto failure (500, likely a bug).

**Failure modes:**

| Failure | Response |
|---|---|
| `X-Shield-Secret` not valid base64url | `400` `MALFORMED_SECRET` |
| Key ID not found in `KeyProvider` | `404` `KEY_NOT_FOUND` with `keyId` in body |
| `KeyProvider` throws (KMS down) | `503` `KEY_PROVIDER_UNAVAILABLE`, `Retry-After: 30` |
| RSA-OAEP decryption fails | `500` `INTERNAL_ERROR` |

---

## Filter 3 — `SignatureVerificationFilter`

**Order:** 3

**Active when:** `nexus.shield.signing-enabled = true` AND `X-Shield-Sig` header is present. If either condition is false, passes through immediately.

**Reads:** `X-Shield-Sig` header, request body stream, `req_key` from `ShieldContext`.

**Writes:** Decoded ciphertext bytes to `ShieldContext.cipherBody` (to prevent `DecryptionFilter` from needing to re-read an already-consumed stream).

**Why before decryption:** Verify the sender's identity before spending CPU on decryption. An attacker sending random ciphertext is rejected at HMAC verification without touching AES-GCM.

**Constant-time comparison:** `MessageDigest.isEqual` is used instead of `Arrays.equals`. Standard byte array comparison short-circuits on the first differing byte — leaking timing information about how many bytes matched. `MessageDigest.isEqual` always compares all bytes in the same time.

**Failure modes:**

| Failure | Response |
|---|---|
| `X-Shield-Sig` not valid base64url | `400` `INVALID_SIGNATURE` |
| HMAC verification fails | `400` `INVALID_SIGNATURE` |

---

## Filter 4 — `DecryptionFilter`

**Order:** 4

**Reads:** Ciphertext from `ShieldContext.cipherBody` (if set by `SignatureVerificationFilter`) or raw from `request.getInputStream()`. `req_key` and `requestIv` from `ShieldContext`.

**Writes:** Replaces the `HttpServletRequest` passed to `chain.doFilter` with a `DecryptedRequestWrapper`.

**`DecryptedRequestWrapper` behaviour:**

- `getInputStream()` / `getReader()` — serve decrypted bytes
- `getContentType()` / `getHeader("Content-Type")` / `getHeaders("Content-Type")` — return the value of `X-Shield-Content-Type` (e.g. `application/json`) so Spring MVC deserialises the body correctly
- All other header access delegates to the original request

**Failure modes:**

| Failure | Response |
|---|---|
| Base64url decode fails | `422` `DECRYPTION_FAILED` |
| AES-GCM auth tag check fails | `422` `DECRYPTION_FAILED` |

---

## Filter 5 — `EncryptionFilter`

**Order:** 5 (innermost on the outbound path)

**Active when:** `ShieldContext` is present (shielded request) AND response status is 2xx. Non-2xx responses pass through unencrypted — error bodies must be readable by clients.

**Reads:** Response body from `CapturedResponseWrapper` buffer. `res_key` from `ShieldContext`.

**Writes:** Encrypted body to the real response output stream. Sets `Content-Type: application/vnd.nexus-shield`, `X-Shield-IV`, and `X-Shield-Content-Type` response headers.

**`CapturedResponseWrapper` behaviour:**

- Buffers `write()` and `print()` calls — body does not go to the real output stream until `EncryptionFilter` reads the buffer and encrypts it
- `flushBuffer()` is a no-op — prevents Spring MVC from committing the response (with plaintext headers) before `EncryptionFilter` can set the shield headers
- `setContentLength` / `setContentLengthLong` are no-ops — the encrypted body length differs from the plaintext length; setting it before encryption would be wrong

**Response IV:** A fresh 12-byte random IV is generated by `SecureRandom` for every response. The request IV is never reused.

---

## `ShieldContext` data flow

```
ShieldContextFilter  ─── creates ──► ShieldContext {
                                       requestId,
                                       keyId,
                                       algorithm,
                                       version,
                                       requestIv,      ← decoded from X-Shield-IV
                                       requestReceivedAt
                                     }

KeyResolutionFilter  ─── adds ───► ShieldContext {
                                       + requestKey    ← HKDF req_key
                                       + responseKey   ← HKDF res_key
                                     }

SignatureVerificationFilter ─ adds ► ShieldContext {
                                       + cipherBody    ← consumed body bytes
                                     }

EncryptionFilter     ─── adds ───► ShieldContext {
                                       + responseIv    ← fresh server IV
                                     }

AuditFilter          ─── reads ──► ShieldContext (for audit record)

ShieldContextFilter  ── removes ──► ShieldContext (finally block)
```
