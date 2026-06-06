# ADR-002: Servlet model over WebFlux for v1

## Status
Accepted

## Context

Spring Boot supports two web programming models:
1. **Spring MVC** — imperative, Servlet/Tomcat, thread-per-request
2. **Spring WebFlux** — reactive, Netty, event-loop with non-blocking I/O

nexus-shield's filter chain needs to intercept HTTP requests and responses, perform cryptographic operations on the body, and hand off to the application. The choice of model affects the filter API (`javax.servlet.Filter` vs `WebFilter`), the threading model, and the operational characteristics under load.

## Decision

Spring MVC / Servlet / Tomcat for v1. WebFlux support via a parallel `WebFilter` implementation is deferred to v2.

`nexus-crypto` is explicitly designed with zero framework dependencies to enable this split — the same crypto engine will be shared without modification.

## Rationale

**nexus-shield is CPU-bound, not I/O-bound.** AES-GCM encryption, AES-GCM decryption, and RSA-OAEP key unwrap are synchronous CPU operations. They complete in microseconds to low milliseconds. They do not wait on network I/O, disk, or external systems.

WebFlux/Netty is designed for workloads where threads sit idle waiting for I/O to complete — database queries, HTTP calls to downstream services, file reads. For those workloads, the reactive model dramatically increases throughput by sharing a small thread pool across many concurrent requests.

For CPU-bound work, reactive offers no throughput advantage and introduces significant complexity:

- Crypto operations cannot run on Netty's event loop threads (blocking is forbidden)
- They would require `publishOn(Schedulers.boundedElastic())` — adding context-switching overhead and reactive operator chains around what should be a simple synchronous operation
- Debugging and reasoning about the execution model becomes substantially harder

**The Servlet model is simpler and correct here.** Thread-per-request means each request's crypto operations run synchronously on a dedicated thread with no additional scheduling complexity.

**Most of nexus-shield's target users are on Spring MVC.** Spring MVC is the default in `spring-boot-starter-web`. Most Spring Boot enterprise applications, particularly in regulated industries (the primary target), use the imperative model. Adding WebFlux support as a first-class requirement in v1 would constrain the design and delay the v1 release without benefit to the majority of users.

## Consequences

**Makes easier:**
- Simpler filter implementation — standard `HttpServletRequest` / `HttpServletResponse` wrappers
- No reactive operator chains around crypto code
- No `publishOn` scheduling decisions
- Standard synchronous testing (`MockMvc`, `@WebMvcTest`)

**Makes harder:**
- Users on Spring WebFlux cannot use nexus-shield in v1
- A v2 `WebFilter` implementation must be built and maintained in parallel
- API surface must be kept compatible with both models — `nexus-crypto` zero-dependency constraint was specifically designed to enable this

**Deferred:**
- WebFlux `WebFilter` implementation — v2. The `nexus-crypto` zero-Spring-dependency constraint is the key enabler.
