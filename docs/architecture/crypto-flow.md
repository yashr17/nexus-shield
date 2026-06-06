# Crypto Flow

This document traces the full cryptographic lifecycle of a single shielded request — from the client generating a master secret to the server returning an encrypted response.

---

## Overview

NS-1 is a hybrid encryption scheme: RSA for key transport, AES-GCM for bulk encryption, HKDF for deriving directional keys. This combination is industry standard — it is structurally how TLS works internally.

| Component | Role |
|---|---|
| RSA-OAEP-SHA256 (2048-bit) | Key transport — wraps the 32-byte master secret for the server |
| HKDF-SHA256 (RFC 5869) | Key derivation — derives two independent 32-byte AES keys from the master secret |
| AES-256-GCM | Bulk encryption — encrypts the request body and response body |

---

## Phase 1 — Server key setup (once per lifecycle)

```
KeyPairGenerator.initialize(2048)
      │
      ▼
RSA-2048 key pair
      │
      ├─── Private key ──► stored in KMS (never leaves boundary)
      │
      └─── Public key ───► served at /nexus-shield/jwk as JWK Set
```

The key ID is derived deterministically:

```
kid = "ns-" + hex(SHA-256(DER-encoded-public-key)[0:16])
```

This means a client that has cached the public key can compute the expected key ID without a round trip, and verify it matches the `X-Shield-Key-Id` header.

---

## Phase 2 — Client request preparation

```
CSPRNG ──► master_secret (32 bytes)
CSPRNG ──► request_IV    (12 bytes)

                master_secret
                     │
                     ▼
              HKDF-Extract
         HMAC-SHA256(salt=32×0x00, IKM=master_secret)
                     │
                     ▼
                    PRK (32 bytes)
                     │
          ┌──────────┴──────────┐
          │                     │
          ▼                     ▼
   HKDF-Expand              HKDF-Expand
   HMAC-SHA256(PRK,         HMAC-SHA256(PRK,
   "nexus-shield-req-v1"   "nexus-shield-res-v1"
   + 0x01)                 + 0x01)
          │                     │
          ▼                     ▼
      req_key (32B)         res_key (32B)
```

```
AES-256-GCM-encrypt(key=req_key, iv=request_IV, plaintext=body)
      │
      ▼
ciphertext + 16-byte GCM auth tag
      │
      ▼
base64url(ciphertext ‖ auth_tag)   ──► request body
```

```
RSA-OAEP-SHA256-encrypt(server_public_key, master_secret)
      │
      ▼
base64url(wrapped_secret)          ──► X-Shield-Secret header
```

---

## Phase 3 — Server request processing

### `KeyResolutionFilter`

```
X-Shield-Secret header
      │
      ▼
base64url-decode ──► wrapped_secret (256 bytes for 2048-bit RSA)
      │
      ▼
RSA-OAEP-SHA256-decrypt(private_key, wrapped_secret)
      │
      ▼
master_secret (32 bytes)
      │
      ▼
[same HKDF as client — identical derivation]
      │
      ├──► req_key (32B) ──► stored in ShieldContext
      └──► res_key (32B) ──► stored in ShieldContext

Arrays.fill(master_secret, 0x00)   ← zeroed immediately
Arrays.fill(prk, 0x00)             ← zeroed immediately
```

### `DecryptionFilter`

```
Request body (base64url string)
      │
      ▼
base64url-decode ──► ciphertext bytes (includes 16-byte auth tag)
      │
      ▼
AES-256-GCM-decrypt(
    key = req_key,
    iv  = base64url-decode(X-Shield-IV header),
    in  = ciphertext
)
      │
      ├── auth tag OK ──► plaintext body ──► DecryptedRequestWrapper
      └── auth tag fail ──► 422 DECRYPTION_FAILED
```

The `DecryptedRequestWrapper` re-exposes the decrypted bytes as a fresh `InputStream` and reports `X-Shield-Content-Type` as the effective `Content-Type` — so Spring MVC sees `application/json` and deserialises normally.

### Controller executes

The controller receives a plain Java object. It has no knowledge of encryption.

---

## Phase 4 — Server response encryption

### `EncryptionFilter`

```
CSPRNG ──► response_IV (12 bytes)    ← always fresh, never reuse request IV

Controller response body (plaintext)
      │
      ▼
AES-256-GCM-encrypt(
    key = res_key,
    iv  = response_IV,
    in  = plaintext
)
      │
      ▼
ciphertext + 16-byte GCM auth tag
      │
      ▼
base64url(ciphertext ‖ auth_tag)   ──► response body

response_IV ──► base64url ──► X-Shield-IV response header
```

`X-Shield-Secret` is NOT included in the response. The client already holds the master secret and can derive `res_key` locally.

---

## Phase 5 — Client response decryption

```
X-Shield-IV response header
      │
      ▼
base64url-decode ──► response_IV (12 bytes)

Response body
      │
      ▼
base64url-decode ──► ciphertext bytes

AES-256-GCM-decrypt(
    key = res_key,    ← derived locally from master_secret
    iv  = response_IV,
    in  = ciphertext
)
      │
      ▼
plaintext response body
```

---

## What travels on the wire vs what never does

| Travels on the wire | Never transmitted |
|---|---|
| `RSA-OAEP(master_secret)` in `X-Shield-Secret` | `master_secret` in plaintext |
| Request IV in `X-Shield-IV` | `req_key` |
| Response IV in `X-Shield-IV` | `res_key` |
| Algorithm identifier `NS-1` | RSA private key |
| Key ID | PRK (HKDF intermediate) |
| AES-GCM ciphertext | Plaintext payload (outside process boundary) |

---

## Why two directional keys

Using the same key for both request encryption and response encryption creates two problems:

1. **IV collision risk** — if the request and response accidentally used the same IV with the same key, AES-GCM produces correlated ciphertexts that can be exploited.
2. **Replay confusion** — a response ciphertext could potentially be replayed as a request.

HKDF with separate labels (`nexus-shield-req-v1`, `nexus-shield-res-v1`) produces two cryptographically independent keys from the same master secret. Neither can be derived from the other. Even with knowledge of `req_key`, computing `res_key` requires the master secret.

---

## Algorithm parameters (locked)

| Parameter | Value | Rationale |
|---|---|---|
| RSA key size | 2048 bits | Industry standard minimum; 3072-bit planned for v2 |
| RSA padding | OAEP with SHA-256 | Semantically secure; SHA-256 for both hash and MGF1 |
| AES key size | 256 bits | Maximum standard AES key size |
| AES mode | GCM | Authenticated encryption — provides both confidentiality and integrity |
| GCM auth tag | 128 bits (16 bytes) | Maximum tag size; non-configurable |
| IV size | 96 bits (12 bytes) | GCM recommended IV size; non-configurable |
| HKDF salt | 32 zero bytes | Zero salt is valid per RFC 5869 when no shared salt exists |
| HKDF hash | SHA-256 | Standard; matches RSA and GCM hash strength |
| HKDF output | 32 bytes per key | AES-256 requires 32-byte key |
| Master secret size | 32 bytes | Sufficient entropy for HKDF; matches AES-256 key size |
