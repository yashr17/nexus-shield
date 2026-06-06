# ADR-004: Wire format design — opaque algorithm identifiers and base64url encoding

## Status
Accepted

## Context

The wire format defines how encrypted payloads and associated metadata are transmitted in HTTP. Three specific decisions required explicit reasoning:

1. **How to identify the algorithm suite** — descriptive string vs. opaque identifier
2. **How to encode binary values** (keys, IVs, ciphertext) in HTTP headers and bodies
3. **How to carry the inner content type** alongside the encrypted outer envelope

## Decision

### 1. Opaque algorithm suite identifiers

Use short opaque identifiers (`NS-1`, `NS-2`) rather than descriptive strings like `RSA-OAEP-SHA256+AES-256-GCM+HKDF-SHA256`.

### 2. base64url without padding for all binary values

All binary header values and the request/response body use base64url encoding (RFC 4648 §5) without padding characters (`=`).

### 3. Separate `X-Shield-Content-Type` header for inner content type

The outer `Content-Type` is always `application/vnd.nexus-shield`. The inner content type (the type of the plaintext payload) is carried in a separate `X-Shield-Content-Type` header.

## Rationale

### Opaque algorithm identifiers

**Against descriptive strings:** A header like `X-Shield-Alg: RSA-OAEP-SHA256+AES-256-GCM+HKDF-SHA256` invites clients and servers to parse and negotiate algorithm components. An attacker could attempt to downgrade the algorithm by substituting a weaker value — and a server that validates field-by-field might accept `RSA-OAEP-SHA1+AES-256-GCM+HKDF-SHA256` as a valid variant.

**For opaque identifiers:** The server validates `X-Shield-Alg` against an explicit allowlist of known identifiers. Unknown values are rejected before any cryptographic operation. `NS-1` has no parseable structure — there is nothing to downgrade. The algorithm details live in documentation, not in the protocol itself.

The identifier also serves as a versioning mechanism. NS-1 and NS-2 are entirely different key agreement schemes (RSA vs. ECDH). A client that sends `NS-1` will always be processed by the NS-1 code path, regardless of what other algorithm suites the server supports.

### base64url without padding

**HTTP headers are text-only.** Raw binary bytes in headers are not safe — many HTTP clients and servers have encoding assumptions that corrupt arbitrary binary. Base64 is the standard solution.

**Standard base64 vs. base64url:** Standard base64 uses `+` and `/` characters. In HTTP query strings and some header contexts, these characters require percent-encoding, which adds length and complexity. base64url replaces `+` with `-` and `/` with `_` — safe in HTTP headers and URLs without escaping.

**Padding:** The `=` padding characters in base64 serve only the encoder — the decoder can determine the correct output length from the input length. Stripping padding is both shorter and avoids confusion in contexts where `=` is a special character (query string key-value separators). Java's `Base64.getUrlDecoder()` and browser `atob` both handle unpadded input correctly.

**Body encoding:** The response body is also base64url-encoded ciphertext rather than raw binary. This keeps the body a text string, compatible with HTTP clients that do not handle raw binary response bodies well, and consistent with the header encoding.

### Separate `X-Shield-Content-Type` header

When the body is encrypted, `Content-Type: application/vnd.nexus-shield` describes the outer envelope. The inner payload type (e.g. `application/json`, `application/xml`) cannot be carried in the same header — it would be ambiguous whether the type refers to the encrypted wrapper or the plaintext payload.

This pattern mirrors the JWE (JSON Web Encryption) `cty` claim, which carries the content type of the payload within a JWE token. The `X-Shield-Content-Type` header is the HTTP equivalent.

`DecryptedRequestWrapper` reports the `X-Shield-Content-Type` value as the effective `Content-Type` to Spring MVC — so `@RequestBody` deserialisers see `application/json` and work correctly without any changes.

## Consequences

**Makes easier:**
- Algorithm downgrade attacks are structurally impossible — no field-level parsing to exploit
- Server-side allowlist validation is a simple set membership check
- Future algorithm suites (NS-2, NS-3) are non-breaking additions — existing clients and servers continue to work
- Binary values in headers are safe across all HTTP clients and intermediaries

**Makes harder:**
- Protocol is not self-describing — a client reading only the headers cannot determine the underlying algorithm parameters without consulting the documentation
- Padding-free base64url requires both sides to implement or use a decoder that handles unpadded input (standard in modern runtimes, but worth testing)
