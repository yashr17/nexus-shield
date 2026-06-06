# nexus-shield-client — Design Document

> Created: 2026-05-12
> Status: Design finalised, pre-implementation

---

## Overview

A standalone TypeScript client that implements the NS-1 protocol client-side and exposes it through a simple Postman-like UI. Primary purpose is to demonstrate the nexus-shield protocol end-to-end — not intended for public release.

---

## Tech Stack

- **Language:** TypeScript
- **Build:** `tsc` only — no bundler
- **Runtime target:** Modern browser + Node.js 18+ via `crypto.subtle`
- **Dependencies:** Zero runtime dependencies
- **Repo:** Separate repository from the Java monorepo

---

## UI Layout

### Top bar
- Server base URL field (e.g. `http://localhost:8080`) — separate from the endpoint path
- Theme toggle (dark / light)

### Two-panel layout

**Left — Request panel**
- Method dropdown (GET, POST, PUT, PATCH, DELETE)
- Endpoint path input
- **Encrypt** button — runs shield encryption, populates headers + body preview, does NOT send
- **Send** button — re-encrypts fresh, fires the fetch, populates response panel

Request tabs:
- **Query Params** — key-value editor, appended to URL on send
- **Headers** — custom header key-value editor; auto-populated with X-Shield-* headers after Encrypt
- **Body** — none / raw (JSON / XML / text selector); plain text editor

**Right — Response panel**
- Status code + status text
- Response time (ms)

Response tabs:
- **Body** — pretty/raw toggle + encrypted/decrypted toggle
- **Headers** — raw response headers

**Internals panel** (shown after Encrypt or Send, collapsible)
- Fetched Key ID
- Generated master secret (base64url)
- Derived request key + request IV (base64url)
- Derived response key (base64url)

**History panel** (sidebar or bottom strip)
- One entry per Send: method + URL + timestamp
- Click to restore full request state (method, URL, query params, headers, body type, body content)

---

## Button Behaviour

| Action | Crypto | Network |
|---|---|---|
| **Encrypt** | Fresh IV + master secret → HKDF → AES-GCM → populate headers + body preview | None |
| **Send** | Same as Encrypt (fresh, independent of any prior Encrypt) | Fires fetch, populates response |

Encrypt and Send always generate fresh encryption. The preview shown after Encrypt is not the exact bytes sent — Send re-encrypts independently. This is intentional: IV reuse is avoided, and the Encrypt button is a visualisation tool, not a staging step.

---

## Protocol Flow (client-side)

1. Fetch JWK from `{serverBaseUrl}/nexus-shield/jwk` — cached in memory per page load
2. Pick the first active key, record `kid`
3. Generate 32-byte random master secret via `crypto.getRandomValues`
4. RSA-OAEP wrap master secret using the server's public key → `X-Shield-Secret`
5. Generate 12-byte random IV via `crypto.getRandomValues` → `X-Shield-IV`
6. HKDF-derive request key and response key from master secret (parameters TBD — see ShieldCryptoEngine)
7. AES-GCM encrypt request body with request key + IV → base64url encode → request body
8. Set all X-Shield-* headers + `Content-Type: application/vnd.nexus-shield`
9. On response: base64url decode body → AES-GCM decrypt with response key + response IV from `X-Shield-IV` response header

---

## Open Prerequisites (before coding)

| # | Item | Status |
|---|---|---|
| 1 | Read `ShieldCryptoEngine` — confirm exact HKDF salt, info bytes, key lengths for request key and response key | **DONE** — salt: 32 zero bytes, info: `"nexus-shield-req-v1"` / `"nexus-shield-res-v1"` as UTF-8 + `0x01`, output: 32 bytes, RSA-OAEP SHA-256/MGF1-SHA-256, AES-GCM 128-bit tag / 12-byte IV |
| 2 | Verify `GET /nexus-shield/jwk` is exempt from shield filter (unshielded pattern or bypass) | **DONE** — `@Unshielded` added at class level on `PublicKeyController`. Endpoint renamed from `/nexus/public-key` to `/nexus-shield/jwk`. |

---

## Out of Scope

- Multiple tabs (deferred — history with restore covers the use case for solo demo)
- npm publishing / public release
- Axios / fetch interceptor library API
- Collections / saved requests (beyond history)
- Authorization tab (shield protocol replaces this)
- Form-data / binary body types
