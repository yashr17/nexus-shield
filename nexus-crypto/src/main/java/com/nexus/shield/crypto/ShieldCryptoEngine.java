package com.nexus.shield.crypto;

import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.spec.MGF1ParameterSpec;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;

import com.nexus.shield.common.ShieldContext;
import com.nexus.shield.common.ShieldCryptoException;

/**
 * Core cryptographic engine implementing the NS-1 protocol: RSA-OAEP unwrap, HKDF key derivation,
 * and AES-256-GCM encrypt/decrypt. All operations are stateless and thread-safe.
 *
 * <p>Key derivation flow: RSA-OAEP decrypts the client-wrapped master secret → HKDF extract
 * (RFC 5869 §2.2, all-zero salt) derives a pseudorandom key → HKDF expand produces separate
 * 256-bit request and response keys written into the {@link ShieldContext}.
 */
public class ShieldCryptoEngine {

    private static final byte[] HKDF_NO_SALT = new byte[32]; // RFC 5869 §2.2 default

    /**
     * Derives per-request AES-256 keys from the RSA-wrapped master secret and writes them into
     * the provided {@link ShieldContext}. The master secret and intermediate pseudorandom key (PRK)
     * are zeroed from memory immediately after use.
     *
     * @param wrappedSecret RSA-OAEP-wrapped master secret bytes (from the client's {@code X-Shield-Secret} header)
     * @param privateKey    server RSA private key used to unwrap the master secret
     * @param context       request context that receives the derived {@code requestKey} and {@code responseKey}
     * @throws ShieldCryptoException if RSA unwrap or HKDF derivation fails
     */
    public void deriveSessionKeys(byte[] wrappedSecret, PrivateKey privateKey, ShieldContext context) {

        byte[] masterSecret = unwrapMasterSecret(wrappedSecret, privateKey);
        byte[] prk = hkdfExtract(masterSecret);
        byte[] requestKey = hkdfExpand(prk, "nexus-shield-req-v1");
        byte[] responseKey = hkdfExpand(prk, "nexus-shield-res-v1");

        Arrays.fill(masterSecret, (byte) 0);
        Arrays.fill(prk, (byte) 0);

        context.setRequestKey(requestKey);
        context.setResponseKey(responseKey);
    }

    private byte[] unwrapMasterSecret(byte[] wrappedSecret, PrivateKey privateKey) {
        try {
            Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
            cipher.init(Cipher.DECRYPT_MODE, privateKey,
                    new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
            return cipher.doFinal(wrappedSecret);
        } catch (Exception e) {
            throw new ShieldCryptoException("RSA-OAEP unwrap failed", e);
        }
    }

    private byte[] hkdfExtract(byte[] masterSecret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
                mac.init(new SecretKeySpec(HKDF_NO_SALT, "HmacSHA256"));
            return mac.doFinal(masterSecret);
        } catch (Exception e) {
            throw new ShieldCryptoException("HKDF extract failed", e);
        }
    }

    private byte[] hkdfExpand(byte[] prk, String label) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(prk, "HmacSHA256"));
            byte[] info = label.getBytes(StandardCharsets.UTF_8);
            mac.update(info);
            mac.update((byte) 0x01);
            return mac.doFinal();
        } catch (Exception e) {
            throw new ShieldCryptoException("HKDF expand failed", e);
        }
    }

    /**
     * Encrypts plaintext with AES-256-GCM using the provided key and IV.
     * The returned bytes include the GCM authentication tag appended by the JCE provider.
     *
     * @param plaintext unencrypted payload bytes
     * @param key       32-byte AES key (typically the derived response key)
     * @param iv        12-byte GCM initialisation vector
     * @return ciphertext with appended 128-bit GCM authentication tag
     * @throws ShieldCryptoException if encryption fails
     */
    public byte[] encrypt(byte[] plaintext, byte[] key, byte[] iv) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            return cipher.doFinal(plaintext);
        } catch (Exception e) {
            throw new ShieldCryptoException("AES-GCM encryption failed", e);
        }
    }

    /**
     * Decrypts AES-256-GCM ciphertext (including the appended authentication tag).
     * Throws if the authentication tag does not match, indicating tampered or corrupt ciphertext.
     *
     * @param ciphertext encrypted bytes with appended 128-bit GCM authentication tag
     * @param key        32-byte AES key (typically the derived request key)
     * @param iv         12-byte GCM initialisation vector
     * @return plaintext bytes
     * @throws ShieldCryptoException if decryption or authentication-tag verification fails
     */
    public byte[] decrypt(byte[] ciphertext, byte[] key, byte[] iv) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            return cipher.doFinal(ciphertext);
        } catch (Exception e) {
            throw new ShieldCryptoException("AES-GCM decryption failed", e);
        }
    }

}
