package com.nexus.shield.common;

/**
 * Base unchecked exception for all nexus-shield errors.
 * Subclasses ({@link KeyNotFoundException}, {@link ShieldCryptoException}) signal specific failure modes
 * that filters handle by writing an appropriate error response.
 */
public class ShieldException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ShieldException(String message) {
        super(message);
    }

    public ShieldException(String message, Throwable cause) {
        super(message, cause);
    }
}
