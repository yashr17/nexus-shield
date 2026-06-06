# Getting Started

This guide takes you from a blank Spring Boot project to a working encrypted endpoint in under 30 minutes.

---

## Prerequisites

- Java 17+
- Spring Boot 3.x
- Maven 3.6+

---

## 1. Add the dependency

Add `nexus-shield-starter` to your `pom.xml`:

```xml
<dependency>
    <groupId>com.nexus</groupId>
    <artifactId>nexus-shield-starter</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

That is the only dependency you need. The starter pulls in the filter chain, autoconfiguration, and a local key provider for development.

---

## 2. Configure

Add the following to `application.yml`:

```yaml
nexus:
  shield:
    enabled: true
    default-mode: opt-in
```

With `default-mode: opt-in`, endpoints are unshielded by default. You opt individual endpoints in using `@Shielded`. This is the safest mode for adding nexus-shield to an existing service — nothing breaks until you explicitly annotate an endpoint.

If you are building a new service and want all endpoints shielded unless explicitly excluded, use `opt-out` instead.

---

## 3. Write a shielded endpoint

```java
import com.nexus.shield.core.annotation.Shielded;
import com.nexus.shield.core.annotation.Unshielded;

@RestController
public class EchoController {

    @PostMapping("/api/secure/echo")
    @Shielded
    public ResponseEntity<Map<String, Object>> echo(@RequestBody Map<String, Object> body) {
        // body arrives as plain JSON — decryption happened transparently in the filter chain
        return ResponseEntity.ok(body);
        // response is transparently encrypted before leaving the filter chain
    }

    @GetMapping("/api/public/hello")
    @Unshielded
    public ResponseEntity<String> hello() {
        return ResponseEntity.ok("hello");
    }
}
```

`@Shielded` requires the request to carry a fully encrypted payload with all shield headers. Any request missing the required headers returns `400 MISSING_SHIELD_HEADERS` before your controller is invoked.

`@Unshielded` explicitly opts an endpoint out of shielding. It is useful for health checks, public endpoints, and actuator paths when running in `opt-out` mode.

---

## 4. Start the application

```bash
mvn spring-boot:run
```

On startup you will see:

```
╔══════════════════════════════════════════════════════════════╗
║  NEXUS-SHIELD: LocalKeyProvider is active.                   ║
║  Keys are in-memory only and lost on restart.                ║
║  DO NOT USE IN PRODUCTION.                                   ║
╚══════════════════════════════════════════════════════════════╝
```

This confirms `LocalKeyProvider` is active. It generates a fresh RSA-2048 key pair in memory and is automatically deactivated when the `prod` or `production` Spring profile is active.

---

## 5. Fetch the public key

```
GET http://localhost:8080/nexus-shield/jwk
```

Response:

```json
{
  "keys": [
    {
      "kty": "RSA",
      "use": "enc",
      "alg": "RSA-OAEP-256",
      "kid": "ns-a3f2e891c04d7b56",
      "n": "<base64url modulus>",
      "e": "AQAB"
    }
  ]
}
```

Cache this key by `kid`. You will reuse it for all requests until the server signals a key rotation via `X-Shield-Rotate: true` in a response header, or until decryption fails (which indicates the server restarted and generated a new key pair).

---

## 6. Send an encrypted request

All values in shield headers are **base64url-encoded without padding** (RFC 4648 §5 — no `+`, `/`, or `=`).

### Step-by-step

**a. Generate a 32-byte master secret** using a CSPRNG.

**b. Derive two AES-256 keys** using HKDF-SHA256:

```
req_key = HKDF-SHA256(
    IKM  = master_secret,
    salt = 32 zero bytes,
    info = "nexus-shield-req-v1",
    L    = 32
)

res_key = HKDF-SHA256(
    IKM  = master_secret,
    salt = 32 zero bytes,
    info = "nexus-shield-res-v1",
    L    = 32
)
```

**c. Generate a random 12-byte IV.**

**d. Encrypt the request body** using AES-256-GCM with `req_key` and the IV. The GCM auth tag (16 bytes) is appended to the ciphertext automatically by standard implementations.

**e. Wrap the master secret** using RSA-OAEP-SHA256 with the server's public key.

**f. Send the request:**

```
POST /api/secure/echo HTTP/1.1
Content-Type: application/vnd.nexus-shield
X-Shield-Version: 1
X-Shield-Alg: NS-1
X-Shield-Key-Id: <kid from JWK>
X-Shield-Secret: <base64url(RSA-OAEP(master_secret))>
X-Shield-IV: <base64url(12-byte IV)>
X-Shield-Content-Type: application/json

<base64url(AES-GCM ciphertext + auth tag)>
```

---

## 7. Decrypt the response

The response body is also encrypted. The server uses `res_key` (which you derived in step b) and a fresh `res_IV` from the `X-Shield-IV` response header.

```
Decrypt:
  key  = res_key       (derived locally — never transmitted)
  iv   = X-Shield-IV   (from response header)
  body = base64url-decode(response body)

plaintext = AES-256-GCM-decrypt(key, iv, body)
```

The `X-Shield-Secret` header is absent on responses. You already hold the master secret — derive `res_key` from it locally.

---

## 8. Verify it worked

A successful round trip looks like:

**Request (wire):**
```
POST /api/secure/echo
Content-Type: application/vnd.nexus-shield
X-Shield-Version: 1
...

dGhpcyBpcyBlbmNyeXB0ZWQ...
```

**Response (wire):**
```
HTTP/1.1 200 OK
Content-Type: application/vnd.nexus-shield
X-Shield-Version: 1
X-Shield-IV: <fresh IV>
X-Shield-Content-Type: application/json

dGhpcyBpcyBhbHNvIGVuY3J5...
```

**After decryption:**
```json
{ "name": "John", "age": 30 }
```

---

## What's next

- [Wire format](wire-format.md) — full header and body specification
- [Configuration reference](configuration-reference.md) — all `nexus.shield.*` properties
- [Security model](security-model.md) — what nexus-shield guarantees and what it does not
- [Architecture](architecture/overview.md) — how the modules and filter chain fit together
