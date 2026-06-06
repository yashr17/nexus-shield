# Contributing

Thank you for your interest in contributing to nexus-shield.

---

## Before you start

- Read the [architecture overview](docs/architecture/overview.md) to understand the module structure and layering rules
- Read the [security model](docs/security-model.md) — security contributions are held to a higher standard of review
- Check open issues before starting work on a new feature

---

## Module boundary rules

These are hard rules enforced by the build. Violations will fail `mvn compile`.

| Module | May depend on | May NOT depend on |
|---|---|---|
| `nexus-common` | JDK only | Anything else |
| `nexus-crypto` | `nexus-common`, JDK | Spring, Jakarta Servlet, any framework |
| `nexus-audit` | `nexus-common`, JDK | `nexus-crypto`, Spring, any framework |
| `nexus-shield-core` | `nexus-common`, `nexus-crypto`, Spring, Jakarta Servlet | `nexus-autoconfigure`, `nexus-starter` |
| `nexus-autoconfigure` | All lower layers | `nexus-starter` |
| `nexus-starter` | `nexus-autoconfigure` (POM only, no code) | — |

The most critical rule: **`nexus-crypto` must have zero Spring dependencies.** The same crypto engine will be shared with a future WebFlux implementation. A Spring import in `nexus-crypto` breaks this plan and will not be accepted.

---

## Cryptographic changes

Changes to `ShieldCryptoEngine`, `HmacSigner`, `LocalKeyProvider`, or any code in `nexus-crypto` require:

1. A clear explanation of why the change is cryptographically correct
2. Reference to the relevant RFC or standard (e.g. RFC 5869 for HKDF, RFC 3447 for RSA-OAEP)
3. Test coverage demonstrating the change behaves correctly on the happy path and fails cleanly on the unhappy path (wrong key, corrupted ciphertext, single-bit flip)

Do not introduce third-party cryptographic libraries. `nexus-crypto` uses `javax.crypto` exclusively — this constraint exists to eliminate supply chain risk in the cryptographic core.

---

## Wire format changes

The wire format is locked after the first non-SNAPSHOT release. Before that:

- Wire format changes require an update to `docs/wire-format.md`
- If the change affects the algorithm suite, a new `X-Shield-Alg` identifier must be proposed
- Additive header changes are non-breaking. Removing or renaming required headers is a breaking change.

---

## Development setup

```bash
# Clone
git clone https://github.com/yashr17/nexus-shield.git
cd nexus-shield

# Build all modules
mvn clean install

# Run the sample application
cd nexus-shield-sample
mvn spring-boot:run
```

Java 17+ and Maven 3.6+ are required. Docker is required for integration tests (Testcontainers).

---

## Running tests

```bash
# Unit tests only
mvn test

# Integration tests (requires Docker)
mvn verify -P integration
```

---

## Code style

- Java 17+ — records, sealed interfaces, pattern matching are all in use or planned
- No third-party crypto libraries in `nexus-crypto`
- No `System.out.println` — use SLF4J (`LoggerFactory.getLogger(...)`)
- No `@SuppressWarnings("unchecked")` without a comment explaining why it is safe
- Comments only when the **why** is non-obvious — well-named methods and variables are preferred over explanatory comments

---

## Pull request process

1. Fork the repository and create a branch from `main`
2. Make your changes with tests
3. Ensure `mvn clean install` passes
4. Update `CHANGELOG.md` under `[Unreleased]`
5. Update documentation in `docs/` if the change affects public behaviour
6. Open a pull request with a clear description of the change and its motivation

---

## Security vulnerabilities

Do not open a public issue for security vulnerabilities. Report them privately via GitHub's security advisory feature (Security → Advisories → Report a vulnerability).
