package com.nexus.shield.crypto;

import java.security.MessageDigest;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Stateless utility for producing and verifying HMAC-SHA256 signatures.
 * Used by {@code SignatureVerificationFilter} to authenticate request payloads
 * when signing is enabled. All methods are thread-safe.
 */
public final class HmacSigner {

    /**
     * Computes an HMAC-SHA256 signature over the given message using the provided key.
     *
     * @param key     the HMAC key bytes
     * @param message the message to sign
     * @return 32-byte HMAC-SHA256 digest
     */
    public byte[] sign(byte[] key, byte[] message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(message);
        } catch (Exception e) {
            throw new IllegalStateException("JVM missing required algorithm: HmacSHA256", e);
        }
    }

    /**
     * Verifies an HMAC-SHA256 signature using a constant-time comparison to prevent timing attacks.
     *
     * @param key               the HMAC key bytes
     * @param message           the message that was signed
     * @param expectedSignature the signature to compare against
     * @return {@code true} if the computed signature matches {@code expectedSignature}
     */
    public boolean verify(byte[] key, byte[] message, byte[] expectedSignature) {
        byte[] computed = sign(key, message);
        return MessageDigest.isEqual(computed, expectedSignature);
    }
}
