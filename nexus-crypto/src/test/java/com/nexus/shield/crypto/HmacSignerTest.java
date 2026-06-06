package com.nexus.shield.crypto;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

public class HmacSignerTest {

    private final HmacSigner signer = new HmacSigner();
    private final byte[] key = new byte[32]; // all zeros, fine for testing
    private final byte[] message = "test-payload".getBytes(StandardCharsets.UTF_8);

    @Test
    public void verifyReturnsTrueForCorrectSignature() {
        byte[] signed = signer.sign(key, message);
        assertTrue(signer.verify(key, message, signed));
    }

    @Test
    public void verifyReturnsFalseForWrongKey() {
        byte[] signed = signer.sign(key, message);
        byte[] newKey = new byte[32];
        newKey[0] = 1;
        assertFalse(signer.verify(newKey, message, signed));
    }

    @Test
    public void verifyReturnsFalseForTamperedMessage() {
        byte[] signed = signer.sign(key, message);
        byte[] tampered = message.clone();
        tampered[tampered.length - 1] ^= 0xFF;
        assertFalse(signer.verify(key, tampered, signed));
    }

    @Test
    public void verifyReturnsFalseForTruncatedSignature() {
        byte[] signed = signer.sign(key, message);
        assertFalse(signer.verify(key, message, Arrays.copyOf(signed, 16)));
    }
}
