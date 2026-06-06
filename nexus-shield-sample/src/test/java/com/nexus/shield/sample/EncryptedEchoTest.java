package com.nexus.shield.sample;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class EncryptedEchoTest {

    @LocalServerPort
    int port;

    @Autowired
    TestRestTemplate restTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void encryptedEchoRoundTrip() throws Exception {
        // 1. Fetch JWK Set and parse the first key
        String jwkJson = restTemplate.getForObject("/nexus-shield/jwk", String.class);
        JsonNode key = objectMapper.readTree(jwkJson).get("keys").get(0);
        String kid = key.get("kid").asText();
        BigInteger modulus = new BigInteger(1, Base64.getUrlDecoder().decode(key.get("n").asText()));
        BigInteger exponent = new BigInteger(1, Base64.getUrlDecoder().decode(key.get("e").asText()));

        // 2. Reconstruct RSA public key from JWK components
        PublicKey serverPublicKey = KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(modulus, exponent));

        // 3. Generate master secret and derive directional keys via HKDF
        byte[] masterSecret = new byte[32];
        new SecureRandom().nextBytes(masterSecret);
        byte[] prk = hkdfExtract(masterSecret);
        byte[] reqKey = hkdfExpand(prk, "nexus-shield-req-v1");
        byte[] resKey = hkdfExpand(prk, "nexus-shield-res-v1");
        Arrays.fill(prk, (byte) 0);

        // 4. Generate request IV and encrypt the plaintext body
        byte[] reqIv = new byte[12];
        new SecureRandom().nextBytes(reqIv);
        byte[] plaintext = "{\"message\":\"hello from test client\"}".getBytes(StandardCharsets.UTF_8);
        byte[] ciphertext = aesGcmEncrypt(reqKey, reqIv, plaintext);
        String encodedCipher = Base64.getUrlEncoder().withoutPadding().encodeToString(ciphertext);

        // 5. RSA-OAEP wrap master secret with server public key
        Cipher rsaCipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        rsaCipher.init(Cipher.ENCRYPT_MODE, serverPublicKey,
                new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
        byte[] wrappedSecret = rsaCipher.doFinal(masterSecret);

        // 6. Build request with all required shield headers
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Shield-Version", "1");
        headers.set("X-Shield-Alg", "NS-1");
        headers.set("X-Shield-Key-Id", kid);
        headers.set("X-Shield-Secret", Base64.getUrlEncoder().withoutPadding().encodeToString(wrappedSecret));
        headers.set("X-Shield-IV", Base64.getUrlEncoder().withoutPadding().encodeToString(reqIv));
        headers.set("X-Shield-Content-Type", "application/json");
        headers.setContentType(MediaType.parseMediaType("application/vnd.nexus-shield"));

        // 7. Send encrypted request
        ResponseEntity<byte[]> response = restTemplate.exchange(
                "/api/secure/echo", HttpMethod.POST,
                new HttpEntity<>(encodedCipher, headers), byte[].class);

        // 8. Decrypt response using res_key and the server-generated response IV
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        byte[] resIv = Base64.getUrlDecoder().decode(response.getHeaders().getFirst("X-Shield-IV"));
        byte[] decodedBytes = Base64.getUrlDecoder().decode(response.getBody());
        byte[] decryptedBody = aesGcmDecrypt(resKey, resIv, decodedBytes);

        // 9. Assert the echoed payload matches what was sent
        JsonNode responseJson = objectMapper.readTree(decryptedBody);
        assertThat(responseJson.get("message").asText()).isEqualTo("hello from test client");
    }

    private byte[] hkdfExtract(byte[] masterSecret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(new byte[32], "HmacSHA256")); // all-zero salt
        return mac.doFinal(masterSecret);
    }

    private byte[] hkdfExpand(byte[] prk, String label) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(prk, "HmacSHA256"));
        mac.update(label.getBytes(StandardCharsets.UTF_8));
        mac.update((byte) 0x01);
        return mac.doFinal();
    }

    private byte[] aesGcmEncrypt(byte[] key, byte[] iv, byte[] plaintext) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        return cipher.doFinal(plaintext);
    }

    private byte[] aesGcmDecrypt(byte[] key, byte[] iv, byte[] ciphertext) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        return cipher.doFinal(ciphertext);
    }
}
