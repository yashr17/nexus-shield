package com.nexus.shield.sample.util;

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

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Developer utility that manually constructs a nexus-shield encrypted request against a hardcoded JWK.
 * Demonstrates the full client-side NS-1 flow: JWK parse → RSA public key reconstruction →
 * master-secret generation → HKDF key derivation → AES-GCM encryption → shield header assembly.
 * Run via {@link #main} to print the ciphertext, headers, and derived response key for manual testing.
 *
 * <p><strong>Not for production use.</strong> Replace with runtime JWK fetch from {@code /nexus-shield/jwk}.
 */
public class ShieldRequestBuilder {

    private static final ObjectMapper objectMapper = new ObjectMapper();

    public static void main(String[] args) {

        try {
            // 0. Initialise
            String jwkJson = "{\"keys\":[{\"kid\":\"ns-27c6fad2580bff07284e99dc04aa2f52\",\"kty\":\"RSA\",\"alg\":\"RSA-OAEP-256\",\"n\":\"qM0YrTJmUbIrEtqq9hMK-mOihzgxDLagPC18DHqCONaEKWKF4YCwEDIdYDBLXU9MbKHOMcXK3HR_GLX0w0nmWiRdMdgiZFaLZSXHk1KQeG4iq2gWhp5zGFoNlQ98oCKXphA7bYyxz-NX1Pxjl-qP6DQN-ofzVIKRKH3o8dDxpuzvNLojTAeDPOFw6k0eG6AmHinzXNBKB-fF5jRgZdD4zAdWEDXMZNLXQUhxABj6SsM_mnie1lHV_iVizQdXh6bWuGXfeZdbB5TFSQ0-NRQGXilvLQdsmMM0w0Aj-Q1cExaYt_ftQg6GFel7hEj95pgEsijBnqwhJBkf9KgnmHjlyw\",\"use\":\"enc\",\"e\":\"AQAB\"}]}";
            byte[] plaintext = "{\"message\":\"hello from custom test\"}".getBytes(StandardCharsets.UTF_8);

            // 1. Fetch JWK Set and parse the first key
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
            byte[] ciphertext = aesGcmEncrypt(reqKey, reqIv, plaintext);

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

            System.out.println("====== Shield Request Builder ======");
            System.out.println("cipherText: " + Base64.getUrlEncoder().withoutPadding().encodeToString(ciphertext));
            System.out.println("headers: " + headers);
            System.out.println("resKey: " + Base64.getUrlEncoder().withoutPadding().encodeToString(resKey));
            System.out.println("====== Shield Request Builder ======");

        } catch (Exception e) {
            e.printStackTrace();
        }

    }

    private static byte[] hkdfExtract(byte[] masterSecret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(new byte[32], "HmacSHA256")); // all-zero salt
        return mac.doFinal(masterSecret);
    }

    private static byte[] hkdfExpand(byte[] prk, String label) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(prk, "HmacSHA256"));
        mac.update(label.getBytes(StandardCharsets.UTF_8));
        mac.update((byte) 0x01);
        return mac.doFinal();
    }

    private static byte[] aesGcmEncrypt(byte[] key, byte[] iv, byte[] plaintext) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        return cipher.doFinal(plaintext);
    }
}
