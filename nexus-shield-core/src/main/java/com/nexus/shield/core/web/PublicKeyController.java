package com.nexus.shield.core.web;

import java.math.BigInteger;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.nexus.shield.common.KeyProvider;
import com.nexus.shield.core.annotation.Unshielded;

/**
 * Exposes active server RSA public keys in JWK Set format at {@code GET /nexus-shield/jwk}.
 * Clients use this endpoint to fetch the current public key(s) for encrypting the master secret
 * before each shielded request. The response is intentionally not shielded ({@link Unshielded})
 * and is cached for one hour ({@code Cache-Control: public, max-age=3600}).
 * Only RSA keys are supported in v1; non-RSA keys cause a 500.
 */
@RestController
@Unshielded
public class PublicKeyController {

    private final KeyProvider keyProvider;

    public PublicKeyController(KeyProvider keyProvider) {
        this.keyProvider = keyProvider;
    }

    @GetMapping("/nexus-shield/jwk")
    public ResponseEntity<Map<String, Object>> getPublicKey() {
        List<Map<String, String>> keyList = keyProvider.getActiveKeyIds().stream()
                .map(keyId -> {
                    if(keyProvider.getPublicKey(keyId) instanceof RSAPublicKey key) {
                        return buildJwkMap(keyId, transformBytes(key.getModulus()),
                                transformBytes(key.getPublicExponent()));
                    } else {
                        throw new IllegalArgumentException("Key '" + keyId + "' is not an RSA key. nexus-shield v1 only supports RSA keys.");
                    }
                })
                .toList();

        Map<String, Object> response = Map.of("keys", keyList);

        return ResponseEntity.ok()
                .header("Cache-Control", "public, max-age=3600")
                .body(response);
    }

    private String transformBytes(BigInteger value) {
        byte[] bytes = value.toByteArray();

        if (bytes.length > 1 && bytes[0] == 0) {
            bytes = Arrays.copyOfRange(bytes, 1, bytes.length);
        }

        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private Map<String, String> buildJwkMap(String keyId, String n, String e) {
        return Map.of(
                "kty", "RSA",
                "use", "enc",
                "alg", "RSA-OAEP-256",
                "kid", keyId,
                "n", n,
                "e", e);
    }

}
