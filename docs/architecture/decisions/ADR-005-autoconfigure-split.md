# ADR-005: Split nexus-autoconfigure from nexus-starter

## Status
Accepted

## Context

Spring Boot starters follow a two-module convention:
- An autoconfigure module containing `@AutoConfiguration` classes and bean definitions
- A starter module that is a POM-only aggregator — no Java code, just dependency declarations

This pattern is used by all Spring Boot first-party starters (e.g. `spring-boot-autoconfigure` + `spring-boot-starter-web`). The question was whether to follow this convention or collapse the two into a single module.

## Decision

Two separate modules:
- `nexus-autoconfigure` — all `@AutoConfiguration` classes, `@Conditional` bean wiring, and supporting classes (health indicator, metrics sink, startup validator)
- `nexus-starter` — POM-only, declares dependencies on `nexus-autoconfigure` and `spring-boot-starter-web`

## Rationale

**Following Spring Boot convention** provides immediate familiarity for anyone who has worked with Spring Boot starters. The two-module structure is not arbitrary — it solves a real problem.

**The autoconfigure / starter split serves advanced users.** A consumer who wants nexus-shield but needs to exclude a specific auto-configuration class (for example, they have their own `KeyProvider` wiring and do not want any of `ShieldCryptoAutoConfiguration`'s beans) can depend directly on `nexus-autoconfigure` and use `@EnableAutoConfiguration(exclude = {...})` with precise control.

If autoconfigure and starter were a single module, the consumer cannot take the autoconfigure logic without also taking the starter's opinionated dependency set.

**The starter module is the safe default.** It pulls in `nexus-autoconfigure` and `spring-boot-starter-web` — everything needed for a working zero-config installation. Typical users only ever interact with `nexus-starter`.

**Conditional bean wiring works best when the autoconfigure module is standalone.** Spring Boot's `@ConditionalOnMissingBean`, `@ConditionalOnClass`, and `@ConditionalOnBean` conditions are evaluated by the `AutoConfigurationImportSelector` when it processes `AutoConfiguration.imports`. The autoconfigure module must be on the classpath before conditions can be evaluated. Separating it from the starter keeps this relationship explicit.

## Consequences

**Makes easier:**
- Advanced users can depend on `nexus-autoconfigure` directly and exclude specific configurations
- The autoconfigure module can be tested independently using `ApplicationContextRunner` without pulling in the full starter dependency set
- Follows Spring Boot conventions — familiar to Spring Boot developers, works correctly with Spring Boot's auto-configuration infrastructure

**Makes harder:**
- Two modules to maintain and version in sync instead of one
- Parent POM must manage both artifacts
- Documentation must explain the distinction to users who have not encountered the pattern before

**Note on `nexus-shield-core`:** The filter chain and wrappers live in `nexus-shield-core` (Layer 2), not in `nexus-autoconfigure` (Layer 3). `nexus-autoconfigure` wires the beans but contains no filter logic. This means `nexus-shield-core` can be used without Spring Boot autoconfiguration — a consumer building a non-Boot Spring application can wire the filters manually by depending on `nexus-shield-core` directly.
