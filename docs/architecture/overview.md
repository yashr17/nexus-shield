# Architecture Overview

nexus-shield is a Spring Boot starter library that provides application-layer payload encryption as a transparent filter chain. This document gives a high-level picture of how the pieces fit together.

For deeper detail on specific topics, see:
- [Module structure](module-structure.md)
- [Crypto flow](crypto-flow.md)
- [Filter chain](filter-chain.md)
- [Architecture decisions](decisions/)

---

## Design goals

**Transparency** — business logic should not need to know about encryption. Controllers receive plain Java objects and return plain Java objects. The filter chain handles all cryptographic operations before and after.

**Separation of concerns** — the crypto engine has zero Spring dependencies. The filter chain has no knowledge of the KMS. The audit system has no knowledge of the crypto engine. Each layer is independently testable and replaceable.

**Pluggability** — the two primary extension points (`KeyProvider`, `AuditSink`) are interfaces in `nexus-common`. The library provides default implementations for development. Production implementations plug in via Spring's `@Bean` mechanism — autoconfiguration backs off automatically when a user-provided bean is present.

**Safety by default** — `LocalKeyProvider` is production-blocked. Debug features are production-blocked. Startup validation fails fast on misconfigured providers. The library is harder to misconfigure dangerously than to configure correctly.

---

## Layered module structure

```
┌─────────────────────────────────────────────────────────────┐
│                    nexus-starter (L4)                       │
│                    POM-only aggregator                      │
└────────────────────────┬────────────────────────────────────┘
                         │
┌────────────────────────▼────────────────────────────────────┐
│                nexus-autoconfigure (L3)                     │
│         @AutoConfiguration, @Conditional bean wiring        │
└─────┬──────────────────┬──────────────────┬─────────────────┘
      │                  │                  │
┌─────▼──────┐  ┌────────▼───────┐  ┌──────▼──────────────┐
│nexus-shield│  │  nexus-audit   │  │   nexus-crypto      │
│   -core    │  │  (L1)          │  │   (L1)              │
│   (L2)     │  │  AuditDispatch │  │   ShieldCryptoEngine│
│  Filters   │  │  Slf4jSink     │  │   LocalKeyProvider  │
│  Wrappers  │  │  JdbcSink      │  │   HmacSigner        │
│  Annotations│ └────────┬───────┘  └──────┬──────────────┘
└─────┬──────┘           │                 │
      │                  │                 │
      └──────────────────┼─────────────────┘
                         │
┌────────────────────────▼────────────────────────────────────┐
│                   nexus-common (L0)                         │
│    KeyProvider, AuditSink, AuditEvent, ShieldContext,       │
│    ShieldHeaders, ShieldOutcome, FilterStage, exceptions    │
└─────────────────────────────────────────────────────────────┘
```

**Dependency rule:** a module may only depend on modules in layers strictly below it.

`nexus-crypto` (L1) has **zero Spring dependencies** by design. This constraint is intentional — the same crypto engine will be shared with a future WebFlux `WebFilter` implementation without modification.

---

## Request lifecycle

```
HTTP Request (encrypted)
        │
        ▼
  ┌─────────────────────┐  order 0
  │     AuditFilter     │  wraps entire chain in try/finally
  │                     │  emits AuditEvent on the way out
  └──────────┬──────────┘
             │
             ▼
  ┌─────────────────────┐  order 1
  │  ShieldContextFilter│  validates headers
  │                     │  builds ShieldContext
  └──────────┬──────────┘
             │
             ▼
  ┌─────────────────────┐  order 2
  │ KeyResolutionFilter │  RSA-OAEP unwrap
  │                     │  HKDF key derivation
  └──────────┬──────────┘
             │
             ▼
  ┌─────────────────────┐  order 3
  │ SignatureVerifica-  │  optional HMAC-SHA256
  │ tionFilter          │  constant-time verify
  └──────────┬──────────┘
             │
             ▼
  ┌─────────────────────┐  order 4
  │  DecryptionFilter   │  AES-256-GCM decrypt
  │                     │  wraps request
  └──────────┬──────────┘
             │
             ▼ (plain JSON)
  ┌─────────────────────┐
  │   Your Controller   │
  └──────────┬──────────┘
             │ (plain JSON response)
             ▼
  ┌─────────────────────┐  order 5
  │  EncryptionFilter   │  AES-256-GCM encrypt
  │                     │  fresh IV per response
  └──────────┬──────────┘
             │
             ▼
HTTP Response (encrypted)
```

---

## Key extension points

### `KeyProvider`

```java
public interface KeyProvider {
    PublicKey getPublicKey(String keyId);
    PrivateKey getPrivateKey(String keyId);
    List<String> getActiveKeyIds();
}
```

Declare a `@Bean` implementing this interface and the `LocalKeyProvider` backs off automatically. This is the integration point for any KMS — Vault, AWS KMS, Azure Key Vault, or a custom file-based store.

### `AuditSink`

```java
public interface AuditSink {
    void record(AuditEvent event);
}
```

Multiple `AuditSink` beans are detected automatically and fanned out to by `AuditDispatcher`. Events are dispatched asynchronously from a bounded queue — a slow or throwing sink does not affect other sinks or the request thread.

---

## What nexus-shield is not

- Not an API gateway — no routing, rate limiting, or circuit breaking
- Not an authentication library — no JWT validation, no Spring Security integration
- Not a replacement for TLS — a complement to it
- Not suitable for streaming payloads — full body buffering is required for AES-GCM
