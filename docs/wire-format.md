# Wire Format

This document is the authoritative specification for the NS-1 protocol wire format. Client implementations must conform to every detail here.

---

## Content type

All shielded HTTP traffic — both requests and responses — uses the content type:

```
application/vnd.nexus-shield
```

The inner content type (the type of the plaintext payload before encryption, or after decryption) is carried separately in the `X-Shield-Content-Type` header. This mirrors the JWE `cty` claim pattern and keeps the outer envelope agnostic of the payload type.

---

## Request headers

| Header | Value | Required |
|---|---|---|
| `Content-Type` | `application/vnd.nexus-shield` | Yes |
| `X-Shield-Version` | `1` | Yes |
| `X-Shield-Alg` | `NS-1` | Yes |
| `X-Shield-Key-Id` | `ns-{first 16 bytes of SHA-256(DER public key), hex-lowercase}` | Yes |
| `X-Shield-Secret` | `base64url(RSA-OAEP-SHA256(master_secret))` | Yes |
| `X-Shield-IV` | `base64url(12-byte random IV)` | Yes |
| `X-Shield-Content-Type` | inner content type, e.g. `application/json` | Yes |
| `X-Shield-Sig` | `base64url(HMAC-SHA256(req_key, ciphertext))` | Optional |

---

## Response headers

| Header | Value | Notes |
|---|---|---|
| `Content-Type` | `application/vnd.nexus-shield` | Always |
| `X-Shield-Version` | `1` | Always |
| `X-Shield-Alg` | `NS-1` | Always |
| `X-Shield-Key-Id` | active key ID | Always |
| `X-Shield-IV` | `base64url(fresh 12-byte server-generated IV)` | Always |
| `X-Shield-Content-Type` | inner content type of the plaintext response | Always |
| `X-Shield-Rotate` | `true` | Only during key rotation window |

`X-Shield-Secret` is absent on responses. The client already holds the master secret and derives `res_key` locally — the response key is never transmitted.

---

## Reserved headers (not enforced in v1)

| Header | Reserved for |
|---|---|
| `X-Shield-Nonce` | v2 — replay protection via Redis nonce store |
| `X-Shield-Mode` | v3 — zero-knowledge mode flag |

---

## Body encoding

```
base64url( [ AES-GCM ciphertext (variable) ][ GCM auth tag (16 bytes fixed) ] )
```

- The AES-GCM ciphertext and 16-byte authentication tag are produced as a single byte sequence by the JCE (`Cipher.doFinal`). No manual framing is needed.
- The entire sequence is base64url-encoded (RFC 4648 §5) **without padding** — no `=` characters.
- The result is written as the HTTP body as a plain text string.
- Request and response bodies follow the same encoding.

---

## Encoding rules

| Value | Encoding |
|---|---|
| All binary header values | base64url, no padding (RFC 4648 §5) |
| Request and response body | base64url, no padding |
| IV | always exactly 12 bytes (96-bit) — AES-GCM standard |
| GCM auth tag | always 16 bytes (128-bit) — non-configurable |

No `+`, `/`, or `=` characters appear anywhere in shield header values or the body.

---

## Key derivation

Both sides derive the same two directional keys from the master secret using HKDF-SHA256 (RFC 5869):

```
PRK     = HMAC-SHA256(salt=32×0x00, IKM=master_secret)

req_key = HMAC-SHA256(PRK, info="nexus-shield-req-v1" || 0x01)   [32 bytes]
res_key = HMAC-SHA256(PRK, info="nexus-shield-res-v1" || 0x01)   [32 bytes]
```

The `0x01` counter byte is the HKDF-Expand T(1) counter per RFC 5869 §2.3. Standard HKDF implementations append it automatically — do not include it manually in the `info` parameter when using a library that implements the full RFC.

The label constants are locked. A v1 client and v2 server will produce different keys — the mismatch is clean and detectable.

---

## Key ID format

```
ns-{first 16 bytes of SHA-256(DER-encoded public key), hex-lowercase}
```

Example: `ns-a3f2e891c04d7b560238de4f1c892b61`

The key ID is deterministic from the public key. A client that has cached the JWK can compute the expected key ID without a round trip and verify it matches the `X-Shield-Key-Id` it received.

---

## JWK endpoint

```
GET /nexus-shield/jwk
```

Returns a JWK Set (RFC 7517). Always a set, even when only one key is active — the dual-key rotation window (two keys simultaneously valid) is a non-breaking change.

```json
{
  "keys": [
    {
      "kty": "RSA",
      "use": "enc",
      "alg": "RSA-OAEP-256",
      "kid": "ns-a3f2e891c04d7b560238de4f1c892b61",
      "n": "<base64url(modulus)>",
      "e": "AQAB"
    }
  ]
}
```

This endpoint is `@Unshielded` — it must be reachable without encryption for client bootstrap. It carries no secret material. Clients should respect `Cache-Control: public, max-age=3600` and re-fetch on `X-Shield-Rotate: true` or on decryption failure (`422 DECRYPTION_FAILED`).

---

## Algorithm suite identifiers

| ID | Algorithm | Status |
|---|---|---|
| `NS-1` | RSA-OAEP-SHA256 (2048-bit) + AES-256-GCM + HKDF-SHA256 | v1 — active |
| `NS-2` | ECDH-P256 + AES-256-GCM + HKDF-SHA256 | v2 — reserved |

The server rejects any `X-Shield-Alg` value it does not recognise before any cryptographic operation runs.

---

## Error responses

Error responses use plain JSON with `Content-Type: application/json`. They are **not** encrypted — error bodies must be readable by clients without a decryption key.

```json
{
  "error": {
    "code": "DECRYPTION_FAILED"
  }
}
```

### Error code catalogue

| Code | HTTP Status | Meaning |
|---|---|---|
| `MISSING_SHIELD_HEADERS` | 400 | One or more required headers absent on a shielded endpoint |
| `MALFORMED_SECRET` | 400 | `X-Shield-Secret` is not valid base64url |
| `MALFORMED_IV` | 400 | `X-Shield-IV` is not valid base64url, or decoded length is not 12 bytes |
| `INVALID_SIGNATURE` | 400 | HMAC-SHA256 verification of the ciphertext failed |
| `KEY_NOT_FOUND` | 404 | The `kid` in `X-Shield-Key-Id` is unknown to this server |
| `DECRYPTION_FAILED` | 422 | AES-GCM authentication tag check failed — wrong key or corrupted ciphertext |
| `KEY_PROVIDER_UNAVAILABLE` | 503 | KMS or key store unreachable — `Retry-After: 30` header included |

---

## Invariants

These constraints are enforced by the server and must be respected by clients:

- Request IV ≠ Response IV — the server always generates a fresh IV for the response
- GCM auth tag length is always 128 bits — non-configurable, not negotiable
- IV length is always 96 bits — non-configurable, not negotiable
- `X-Shield-Secret` is absent on responses — transmitting it would defeat the zero-knowledge guarantee
- The master secret must be generated by a CSPRNG — the library cannot enforce this but client correctness depends on it
