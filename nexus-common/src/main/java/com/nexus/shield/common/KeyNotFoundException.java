package com.nexus.shield.common;

/**
 * Thrown by a {@link KeyProvider} when the requested keyId is unknown.
 * Maps to {@link ShieldOutcome#KEY_NOT_FOUND} (HTTP 404).
 */
public class KeyNotFoundException extends ShieldException {

    private static final long serialVersionUID = 1L;

    public KeyNotFoundException(String keyId) {
        super("Key not found: " + keyId);
    }

}
