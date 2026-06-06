# ADR-003: RSA-OAEP + HKDF + AES-256-GCM hybrid scheme (NS-1)

## Status
Accepted

## Context

nexus-shield must encrypt HTTP request and response bodies end-to-end. Several cryptographic approaches are available:

1. **Symmetric only (pre-shared key)** — both sides share a secret AES key established out-of-band or via a session store
2. **Raw RSA** — encrypt the payload directly with the server's RSA public key
3. **Hybrid (RSA key transport + AES bulk encryption)** — generate a per-request symmetric key, encrypt the payload with AES, wrap the symmetric key with RSA
4. **ECDH key agreement** — use an ephemeral Diffie-Hellman exchange to establish a shared secret

The algorithm choices must satisfy:
- Semantic security (same plaintext → different ciphertext on each encryption)
- Authenticated encryption (tampering is detectable)
- No server-side session state
- Standard algorithms available in `javax.crypto` without third-party libraries
- Per-request key material (compromise of one request does not affect others)

## Decision

NS-1: RSA-OAEP-SHA256 (2048-bit) for key transport, HKDF-SHA256 for key derivation, AES-256-GCM for bulk encryption. NS-2 (ECDH) is reserved for v2.

## Rationale

### Why hybrid, not symmetric only

Symmetric-only requires a shared secret. Distributing and rotating that secret securely is the hard problem — it requires infrastructure (Redis, a session store, a KMS with a symmetric API). nexus-shield's design principle is no server-side session state. A hybrid scheme solves key distribution without server state: the server's RSA public key is static and publicly distributed; each request's AES key is ephemeral and carries its own key transport.

### Why hybrid, not raw RSA

RSA has two critical limitations for bulk encryption:
1. **Size limit** — RSA-OAEP-2048 can encrypt at most 190 bytes (2048/8 - 2×32 - 2 = 190 for SHA-256). A typical JSON request body is larger.
2. **Determinism** — Raw RSA (textbook RSA) is deterministic. Encrypting the same plaintext twice produces the same ciphertext. This breaks semantic security.

RSA-OAEP solves determinism (randomised padding), but the size limit remains. This is why the industry standard (TLS, S/MIME, PGP) uses hybrid: RSA for key transport of a small symmetric key, AES for bulk encryption.

### Why RSA-OAEP, not raw RSA for the key transport step

Even for the 32-byte master secret, raw RSA is unacceptable. Raw RSA is malleable — an attacker can transform a ciphertext into a different ciphertext that decrypts to a related plaintext without knowing the plaintext. RSA-OAEP provides semantic security: two encryptions of the same master secret produce different ciphertexts, and the ciphertexts are non-malleable.

SHA-256 is used for both the OAEP hash and MGF1 mask generation. Using SHA-256 for both is conservative — many implementations use SHA-256/SHA-1, but SHA-256/SHA-256 is stronger and recommended for new designs.

### Why HKDF, not direct use of the master secret as an AES key

A randomly generated 32-byte value is uniform random entropy — it is technically suitable as an AES-256 key. However:

1. **Directional key separation** — using the same key for both request and response encryption creates a theoretical attack surface. HKDF with domain-separating labels (`nexus-shield-req-v1`, `nexus-shield-res-v1`) produces two keys that are mathematically independent even though they share the same source material.
2. **Key stretching discipline** — HKDF is the standard key derivation primitive (RFC 5869) and using it correctly here establishes the right pattern for future extensions (v2 ECDH uses the same derivation step).
3. **Label versioning** — the `-v1` suffix in the label is load-bearing. A v1 client and v2 server produce different keys, making the mismatch detectable and the error clean.

### Why AES-256-GCM, not AES-CBC or ChaCha20

- **AES-CBC** requires a separate MAC for authentication (AES-CBC + HMAC). GCM provides authenticated encryption in a single pass. Using AES-CBC without a MAC is trivially malleable — an attacker can flip bits in the ciphertext to predictably flip bits in the plaintext.
- **ChaCha20-Poly1305** is a good alternative but has less JCE ecosystem support than AES-GCM, particularly in older JVM versions and HSM environments.
- **AES-256-GCM** is the standard authenticated encryption primitive for this use case, supported universally, and hardware-accelerated on modern CPUs via AES-NI.

### Why not ECDH in v1

ECDH eliminates the RSA key transport step and provides forward secrecy — compromise of the server's long-term key does not expose past sessions. However:

- Client implementation complexity is higher (ephemeral key pair generation, DH computation)
- Forward secrecy is not a v1 requirement
- The RSA public key infrastructure (JWK endpoint, key ID format) is simpler to implement and reason about for the first version

ECDH is planned for v2 as NS-2. The wire format (`X-Shield-Alg`) and `KeyProvider` SPI are designed to accommodate it without breaking changes.

## Consequences

**Makes easier:**
- No server-side session state — each request is fully self-contained
- Standard algorithm suite — available in every JVM via `javax.crypto`
- No third-party crypto dependencies — no supply chain risk
- Key transport is one RSA operation per request — overhead is bounded and predictable (~200µs)
- The JWK endpoint is simple — a static public key, no session management

**Makes harder:**
- No forward secrecy in v1 — compromise of the RSA private key exposes all past traffic that was captured
- Client must implement RSA-OAEP and HKDF — more complex than a pre-shared symmetric key
- Per-request RSA overhead — ~200µs per request vs ~20µs for ECDH (v2) or ~1µs for symmetric

**Deferred:**
- Forward secrecy — v2 ECDH (NS-2)
