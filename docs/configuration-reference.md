# Configuration Reference

All nexus-shield configuration lives under the `nexus.shield` prefix in `application.yml` or `application.properties`.

---

## Core properties

| Property | Type | Default | Description |
|---|---|---|---|
| `nexus.shield.enabled` | `boolean` | `true` | Global kill switch. When `false`, all filters are registered but immediately call `chain.doFilter()` — complete no-op on the wire. Audit events still fire with outcome `SHIELD_DISABLED`. Health indicator reports `OUT_OF_SERVICE`. |
| `nexus.shield.default-mode` | `string` | `opt-in` | Controls which endpoints are shielded when no pattern or annotation matches. `opt-in`: unshielded by default — safe for brownfield adoption. `opt-out`: shielded by default — recommended for new services. |
| `nexus.shield.signing-enabled` | `boolean` | `false` | When `true`, `SignatureVerificationFilter` requires `X-Shield-Sig` on every shielded request. Requests without a valid HMAC-SHA256 signature are rejected with `400 INVALID_SIGNATURE`. |
| `nexus.shield.allowed-algorithms` | `List<String>` | `[NS-1]` | Algorithm suite identifiers this server accepts. See [Algorithm lockdown](#algorithm-lockdown). |

---

## Shielding patterns

| Property | Type | Default | Description |
|---|---|---|---|
| `nexus.shield.shielded-patterns` | `List<String>` | `[]` | Ant path patterns. Requests matching any pattern are always shielded, regardless of annotations or `default-mode`. Evaluated before annotation inspection. |
| `nexus.shield.unshielded-patterns` | `List<String>` | `[]` | Ant path patterns. Requests matching any pattern are always bypassed, regardless of annotations or `default-mode`. Takes precedence over `shielded-patterns`. |

Pattern examples:

```yaml
nexus:
  shield:
    shielded-patterns:
      - /api/payments/**
      - /api/users/*/profile
    unshielded-patterns:
      - /actuator/**
      - /public/**
      - /nexus-shield/jwk
```

---

## Precedence chain

When a request arrives, `ShieldContextFilter` applies the following decision chain in order — first match wins:

```
1. nexus.shield.enabled = false?       → bypass (SHIELD_DISABLED)
2. Path matches unshielded-patterns?   → bypass (BYPASS_ACTIVE)
3. Path matches runtime bypass registry (TTL-based)? → bypass (BYPASS_ACTIVE)
4. Path matches shielded-patterns?     → shield it
5. Handler has @Unshielded?            → bypass (BYPASS_ACTIVE)
6. Handler has @Shielded?              → shield it
7. Fall back to default-mode setting
```

---

## Minimal configuration

```yaml
nexus:
  shield:
    enabled: true
    default-mode: opt-in
```

This is the only configuration required for local development. `LocalKeyProvider` is wired automatically.

---

## Typical production configuration

```yaml
nexus:
  shield:
    enabled: true
    default-mode: opt-out
    signing-enabled: true
    unshielded-patterns:
      - /actuator/health
      - /nexus-shield/jwk
```

In production, provide a `KeyProvider` bean backed by your KMS (e.g. HashiCorp Vault). `LocalKeyProvider` will not activate when the `prod` or `production` Spring profile is active.

---

## Annotations

Annotations provide method-level and class-level control. They are evaluated after pattern matching.

| Annotation | Target | Behaviour |
|---|---|---|
| `@Shielded` | Class, Method | Endpoint requires encrypted request and returns encrypted response |
| `@Unshielded` | Class, Method | Endpoint is explicitly excluded from shielding |

Applying `@Shielded` at the class level shields all endpoints in that controller. A method-level `@Unshielded` on one method overrides the class-level annotation for that method (annotation inspection checks method first, then class).

---

## Algorithm lockdown

`ShieldContextFilter` validates the `X-Shield-Alg` header on every shielded request against two layers:

| Layer | Check | Error |
|---|---|---|
| Library-known | Is the identifier defined in `ShieldHeaders` (`NS-1`, `NS-2`)? | `400 UNSUPPORTED_ALGORITHM` |
| Server-permitted | Is the identifier in `nexus.shield.allowed-algorithms`? | `400 ALGORITHM_NOT_PERMITTED` |

The distinction matters: `UNSUPPORTED_ALGORITHM` means the client sent something the library has never heard of. `ALGORITHM_NOT_PERMITTED` means the algorithm is valid (e.g. `NS-2`) but this server has chosen not to accept it.

Default allows only `NS-1`. To accept both v1 and v2 once NS-2 is implemented:

```yaml
nexus:
  shield:
    allowed-algorithms:
      - NS-1
      - NS-2
```

---

## Debug features

All debug properties are under `nexus.shield.debug.*`. Every debug feature defaults to `false`. If the active Spring profile is `prod` or `production`, all debug features are suppressed at bean-creation time and an `ERROR` banner is logged — they cannot produce output in production regardless of property values.

### `nexus.shield.debug.log-plaintext`

```yaml
nexus:
  shield:
    debug:
      log-plaintext: true
```

When `true`, logs decrypted request bodies (`DecryptionFilter`) and pre-encryption response bodies (`EncryptionFilter`) at `TRACE` level. Encryption is still applied on the wire — this only affects log output.

To see the output, set the log level on the filter classes:

```yaml
logging:
  level:
    com.nexus.shield.core.filter.DecryptionFilter: TRACE
    com.nexus.shield.core.filter.EncryptionFilter: TRACE
```

**Production guard:** if `spring.profiles.active` includes `prod` or `production`, this property is treated as `false` and an `ERROR` banner is logged. Not overridable.

### `nexus.shield.debug.actuator-bypass-enabled`

```yaml
nexus:
  shield:
    debug:
      actuator-bypass-enabled: true
```

When `true`, registers a `ShieldBypassRegistry` bean and the `POST /actuator/nexus-shield-bypass` endpoint. Bypass entries are Ant-pattern + TTL pairs added at runtime without restarting the application.

**Add a bypass:**

```bash
curl -X POST http://localhost:8080/actuator/nexus-shield-bypass \
  -H "Content-Type: application/json" \
  -d '{"pattern":"/api/payments/process","ttlSeconds":300,"reason":"Debugging UAT-2041"}'
```

**List active bypasses:**

```bash
curl http://localhost:8080/actuator/nexus-shield-bypass
```

Every bypassed request emits a `BYPASS_ACTIVE` audit event — bypasses are fully audited. Entries auto-expire after the TTL; no manual cleanup is needed. The `reason` field is mandatory and is logged at `WARN` level as an audit trail.

**Production guard:** same as `log-plaintext` — suppressed when profile is `prod` or `production`. The endpoint and registry beans are not registered at all when suppressed.

### Startup banners

When any debug feature is active in a non-production profile, a `WARN` banner is printed on startup:

```
================================================================
  NEXUS-SHIELD: DEBUG MODE ACTIVE
  logPlaintext=true | actuatorBypassEnabled=false
  Plaintext payloads may appear in logs.
  This must not be enabled in production.
================================================================
```

When `nexus.shield.enabled=false`, a separate banner is printed:

```
================================================================
  NEXUS-SHIELD: SHIELD IS DISABLED
  All requests pass through unencrypted.
  Set nexus.shield.enabled=true to re-enable.
================================================================
```

---

## Spring Boot Actuator integration

When `spring-boot-starter-actuator` is on the classpath, nexus-shield registers a `HealthIndicator` under the key `nexusShield`:

```json
{
  "nexusShield": {
    "status": "UP",
    "details": {
      "activeKeys": 1
    }
  }
}
```

| `status` | Meaning |
|---|---|
| `UP` | `KeyProvider` returned at least one active key ID and key resolution succeeded |
| `DOWN` | `KeyProvider` is unreachable or returned no active keys |
| `OUT_OF_SERVICE` | `nexus.shield.enabled` is `false` |

---

## Micrometer metrics

When `micrometer-core` is on the classpath, the following metrics are registered automatically:

| Metric | Type | Tag | Description |
|---|---|---|---|
| `nexus.shield.requests` | Counter | `outcome` | Incremented on every shielded request |
| `nexus.shield.request.duration` | Timer | `outcome` | End-to-end latency from first filter to `AuditFilter` |

The `outcome` tag maps to `ShieldOutcome` enum values: `SUCCESS`, `DECRYPTION_FAILED`, `MISSING_SHIELD_HEADERS`, `KEY_NOT_FOUND`, `BYPASS_ACTIVE`, `SHIELD_DISABLED`, etc.

---

## Property reference — complete list

```yaml
nexus:
  shield:
    enabled: true                    # boolean, default true
    default-mode: opt-in             # opt-in | opt-out, default opt-in
    signing-enabled: false           # boolean, default false
    shielded-patterns: []            # List<String>, Ant patterns
    unshielded-patterns:             # List<String>, Ant patterns
      - /actuator/**
    allowed-algorithms:              # List<String>, default [NS-1]
      - NS-1
    debug:
      log-plaintext: false           # boolean — suppressed in prod/production profiles
      actuator-bypass-enabled: false # boolean — suppressed in prod/production profiles
```

All properties have IDE autocompletion and inline documentation via `spring-configuration-metadata.json` bundled in the `nexus-autoconfigure` JAR.
