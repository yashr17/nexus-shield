package com.nexus.shield.crypto;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.logging.Logger;

import com.nexus.shield.common.KeyNotFoundException;
import com.nexus.shield.common.KeyProvider;

/**
 * Development-only {@link KeyProvider} that generates an ephemeral 2048-bit RSA key pair on startup.
 * Key material is held in memory and lost on every restart. A prominent {@code WARNING} log is emitted
 * at construction time to discourage production use. The key identifier is derived from the SHA-256
 * fingerprint of the public key ({@code ns-<first-16-hex-bytes>}).
 *
 * <p><strong>Do not use in production.</strong> Replace with a KMS- or HSM-backed implementation.
 */
public class LocalKeyProvider implements KeyProvider {

    private static final Logger log = Logger.getLogger(LocalKeyProvider.class.getName());
    private static final int RSA_KEY_SIZE = 2048;

    private final KeyPair keyPair;
    private final String keyId;

    public LocalKeyProvider() {

        KeyPairGenerator keyPairGenerator;
        try {
            keyPairGenerator = KeyPairGenerator.getInstance("RSA");
            keyPairGenerator.initialize(RSA_KEY_SIZE, new SecureRandom());
            keyPair = keyPairGenerator.generateKeyPair();

            byte[] hash = MessageDigest.getInstance("SHA-256").digest(keyPair.getPublic().getEncoded());
            keyId = "ns-" + HexFormat.of().formatHex(hash, 0, 16);

            log.warning("\n╔══════════════════════════════════════════════════════════════╗\n" +
                    "║  NEXUS-SHIELD: LocalKeyProvider is active.                   ║\n" +
                    "║  Keys are in-memory only and lost on restart.                ║\n" +
                    "║  DO NOT USE IN PRODUCTION.                                   ║\n" +
                    "╚══════════════════════════════════════════════════════════════╝");

        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM missing required algorithm", e);
        }
    }

    @Override
    public PublicKey getPublicKey(String requestedKeyId) {
        if (!this.keyId.equals(requestedKeyId)) {
            throw new KeyNotFoundException(requestedKeyId);
        }
        return keyPair.getPublic();
    }

    @Override
    public PrivateKey getPrivateKey(String requestedKeyId) {
        if (!this.keyId.equals(requestedKeyId)) {
            throw new KeyNotFoundException(requestedKeyId);
        }
        return keyPair.getPrivate();
    }

    @Override
    public List<String> getActiveKeyIds() {
        return List.of(keyId);
    }
}
