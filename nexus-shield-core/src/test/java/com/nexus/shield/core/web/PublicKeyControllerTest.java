package com.nexus.shield.core.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import com.nexus.shield.crypto.LocalKeyProvider;

public class PublicKeyControllerTest {

    private final LocalKeyProvider keyProvider = new LocalKeyProvider();
    private final PublicKeyController controller = new PublicKeyController(keyProvider);

    @Test
    public void getPublicKeyReturns200() {
        ResponseEntity<Map<String, Object>> response = controller.getPublicKey();

        assertEquals(200, response.getStatusCode().value());
    }

    @Test
    public void getPublicKeySetsCacheControlHeader() {
        ResponseEntity<Map<String, Object>> response = controller.getPublicKey();

        assertEquals("public, max-age=3600", response.getHeaders().getCacheControl());
    }

    @Test
    public void responseContainsOneKey() {
        ResponseEntity<Map<String, Object>> response = controller.getPublicKey();

        Map<String, Object> body = response.getBody();
        assertNotNull(body);
        @SuppressWarnings("unchecked")
        List<Map<String, String>> keys = (List<Map<String, String>>) body.get("keys");
        assertEquals(1, keys.size());
    }

    @Test
    public void jwkContainsRequiredFields() {
        ResponseEntity<Map<String, Object>> response = controller.getPublicKey();

        Map<String, Object> body = response.getBody();
        assertNotNull(body);
        @SuppressWarnings("unchecked")
        Map<String, String> jwk = ((List<Map<String, String>>) body.get("keys")).get(0);
        assertEquals("RSA",          jwk.get("kty"));
        assertEquals("enc",          jwk.get("use"));
        assertEquals("RSA-OAEP-256", jwk.get("alg"));
        assertNotNull(jwk.get("kid"));
        assertNotNull(jwk.get("n"));
        assertNotNull(jwk.get("e"));
    }

    @Test
    public void jwkKeyIdMatchesProvider() {
        String expectedKeyId = keyProvider.getActiveKeyIds().get(0);
        ResponseEntity<Map<String, Object>> response = controller.getPublicKey();

        Map<String, Object> body = response.getBody();
        assertNotNull(body);
        @SuppressWarnings("unchecked")
        Map<String, String> jwk = ((List<Map<String, String>>) body.get("keys")).get(0);
        assertEquals(expectedKeyId, jwk.get("kid"));
    }
}
