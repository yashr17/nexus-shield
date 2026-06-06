# ADR-001: Multi-module Maven architecture

## Status
Accepted

## Context

nexus-shield needs to be distributed as a reusable library. The library has distinct concerns — cryptographic primitives, Spring integration, audit, autoconfiguration — that ideally should not be forced onto consumers' classpaths together. There are three common options:

1. **Single module** — one Maven artifact containing all code
2. **Multi-module mono-repo** — multiple Maven modules in a single repository, published as separate artifacts
3. **Multi-repo** — each module in its own repository with independent CI and versioning

## Decision

Multi-module Maven mono-repo. The modules are:

```
nexus-common        Layer 0 — interfaces and constants
nexus-crypto        Layer 1 — crypto engine (zero Spring)
nexus-audit         Layer 1 — audit system (zero Spring)
nexus-shield-core   Layer 2 — Spring Servlet integration
nexus-autoconfigure Layer 3 — Spring Boot autoconfiguration
nexus-starter       Layer 4 — distribution POM
```

## Rationale

**Against single module:** No structural enforcement of module boundaries. The most critical constraint — that `nexus-crypto` has zero Spring dependencies — cannot be expressed or verified by the build system. Everything lands on the consumer's classpath whether they want it or not.

**Against multi-repo:** Too much coordination overhead during active development. Moving an interface from `nexus-common` to `nexus-crypto` would require PRs in two repositories, version bumps, and updated dependency declarations. During early development, this friction slows iteration without benefit.

**For multi-module mono-repo:**
- Module boundary violations are build failures, not code review findings
- The `nexus-crypto` zero-Spring constraint is enforced by Maven's dependency declarations
- A single `mvn install` builds and installs all modules in dependency order
- Advanced users can depend on `nexus-autoconfigure` and exclude specific auto-configurations
- Normal users get the opinionated zero-config path via `nexus-starter`
- Follows the pattern of all Spring Boot first-party starters

**Against Gradle:** Maven is more widely adopted in the Java enterprise ecosystem that nexus-shield targets. Maven artifacts are consumed without issues from Gradle projects.

## Consequences

**Makes easier:**
- Build-time enforcement of dependency constraints between layers
- Independent testing of `nexus-crypto` without Spring on the classpath
- Future `nexus-webflux` module can share the crypto engine without modifications
- Maven Central publication of individual artifacts

**Makes harder:**
- Parent POM dependency management requires maintenance as Spring Boot versions change
- Module boundary violations that the build cannot detect (semantic rather than import-level) still require code review discipline
