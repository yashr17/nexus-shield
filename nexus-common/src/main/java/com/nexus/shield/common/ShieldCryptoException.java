package com.nexus.shield.common;

/**
 * Thrown when a cryptographic operation fails (decryption, key derivation, or provider unavailability).
 * Wraps the underlying cause; callers should inspect the cause for diagnostics.
 */
public class ShieldCryptoException extends ShieldException {

    private static final long serialVersionUID = 1L;

    public ShieldCryptoException(String message, Throwable cause) {
        super(message, cause);
    }

}
