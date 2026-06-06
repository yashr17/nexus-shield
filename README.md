# nexus-shield

Application-layer payload encryption for Spring Boot microservices. Intercepts HTTP traffic at the filter level, decrypts requests before they reach your controllers, and re-encrypts responses before they leave — transparent to business logic.

---

## The problem

TLS protects data between network hops. But TLS terminates at infrastructure boundaries — reverse proxies, API gateways, load balancers, log aggregators, APM tools. The moment it terminates, your payload is plaintext and visible to anything in the runtime environment.

nexus-shield moves the encryption boundary from the network layer into the application layer. Infrastructure components carry the traffic but cannot read it.

---

## How it works

Every shielded request passes through a six-filter Servlet pipeline:

```
Inbound:
  ShieldContextFilter          → validate headers, build ShieldContext
  KeyResolutionFilter          → unwrap master secret (RSA-OAEP), derive session keys (HKDF)
  SignatureVerificationFilter  → verify HMAC on ciphertext (optional)
  DecryptionFilter             → AES-256-GCM decrypt, hand plain body to controller

  [ your controller executes here with plain JSON ]

Outbound:
  EncryptionFilter             → AES-256-GCM encrypt response with a fresh IV
  AuditFilter                  → emit audit event regardless of outcome
```

The cryptographic protocol (NS-1) uses RSA-OAEP for key transport, HKDF-SHA256 to derive two directional session keys, and AES-256-GCM for payload encryption. The master secret and all derived key material are zeroed from memory after use.

→ Full protocol walkthrough: [docs/architecture/crypto-flow.md](docs/architecture/crypto-flow.md)

---

## Quick start

**1. Add the dependency**

```xml
<dependency>
    <groupId>com.nexus</groupId>
    <artifactId>nexus-shield-starter</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

**2. Configure**

```yaml
nexus:
  shield:
    enabled: true
    default-mode: opt-in
```

**3. Annotate your endpoints**

```java
@PostMapping("/api/payments/process")
@Shielded
public ResponseEntity<PaymentResult> process(@RequestBody PaymentRequest req) {
    // req arrives as plain Java — decryption is transparent
    return ResponseEntity.ok(service.process(req));
    // response is transparently encrypted before leaving the filter chain
}
```

**4. Fetch the server's public key and start encrypting**

```
GET /nexus-shield/jwk
```

→ Step-by-step setup including client-side encryption: [docs/getting-started.md](docs/getting-started.md)

---

## Documentation

### If you want to use nexus-shield

| | |
|---|---|
| [Getting started](docs/getting-started.md) | Prerequisites, setup, JWK fetch, sending your first encrypted request |
| [Configuration reference](docs/configuration-reference.md) | All `nexus.shield.*` properties, shielding model, annotations, Actuator, Micrometer |
| [Wire format](docs/wire-format.md) | Header tables, body encoding, error codes — needed only if writing a client from scratch |

### If you want to understand the design

| | |
|---|---|
| [Architecture overview](docs/architecture/overview.md) | Design goals, layered module diagram, request lifecycle |
| [Module structure](docs/architecture/module-structure.md) | What lives in each module and why, dependency rules |
| [Filter chain](docs/architecture/filter-chain.md) | The six filters in detail — ordering, reads, writes, failure modes |
| [Crypto flow](docs/architecture/crypto-flow.md) | Phase-by-phase trace of NS-1: HKDF derivation, RSA-OAEP wrap, AES-GCM encrypt |
| [Security model](docs/security-model.md) | What nexus-shield guarantees, and what it explicitly does not protect against |

### If you want to contribute or extend it

| | |
|---|---|
| [Contributing](CONTRIBUTING.md) | Module boundary rules, crypto change policy, PR process |
| [ADR-001](docs/architecture/decisions/ADR-001-multi-module.md) · [ADR-002](docs/architecture/decisions/ADR-002-servlet-vs-reactive.md) · [ADR-003](docs/architecture/decisions/ADR-003-rsa-oaep-hkdf.md) · [ADR-004](docs/architecture/decisions/ADR-004-wire-format.md) · [ADR-005](docs/architecture/decisions/ADR-005-autoconfigure-split.md) | Architecture Decision Records — why decisions were made, not just what they are |
| [Roadmap](docs/roadmap.md) | What is planned, what is not |

---

## Status

| Milestone | Status |
|---|---|
| M1 — Crypto engine (RSA-OAEP, AES-GCM, HKDF, HMAC) | Complete |
| M2 — Servlet filter chain, request/response wrappers | Complete |
| M3 — Audit (async dispatch, SLF4J sink, JDBC sink) | Complete |
| M5 — Autoconfiguration, health indicator, Micrometer metrics, startup validator | Complete |
| M4 — HashiCorp Vault `KeyProvider` + key rotation | Planned |
| M6 — Field-level `@Sensitive` annotation | Planned |

---

## Requirements

- Java 17+
- Spring Boot 3.x
- Spring MVC / Tomcat — WebFlux support planned for v2

---

## License

MIT
