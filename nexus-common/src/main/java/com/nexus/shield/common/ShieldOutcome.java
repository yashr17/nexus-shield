package com.nexus.shield.common;

/**
 * Enumerates every possible outcome of shield filter-chain processing for a single request.
 * Error outcomes carry an HTTP status code; non-error outcomes ({@code SUCCESS}, {@code SHIELD_DISABLED},
 * {@code BYPASS_ACTIVE}) are used for audit purposes only and do not produce error responses.
 * Use {@link #isError()} to distinguish error from non-error outcomes.
 */
public enum ShieldOutcome {

    MISSING_SHIELD_HEADERS(400, "Required headers absent on a shielded endpoint"),
    UNSUPPORTED_ALGORITHM(400, "X-Shield-Alg value unknown to this library version"),
    ALGORITHM_NOT_PERMITTED(400, "Algorithm known but not in server's allowed list"),
    INVALID_SIGNATURE(400, "HMAC verification failed — payload tampered"),
    MALFORMED_SECRET(400, "X-Shield-Secret not valid base64url"),
    MALFORMED_IV(400, "X-Shield-IV not valid base64url or wrong length"),
    KEY_NOT_FOUND(404, "keyId in X-Shield-Key-Id unknown to this server"),
    DECRYPTION_FAILED(422, "AES-GCM decryption produced authentication failure"),
    KEY_PROVIDER_UNAVAILABLE(503, "KMS/Vault unreachable — temporary"),
    INTERNAL_ERROR(500, "Unexpected internal error in shield processing"),
    SHIELD_DISABLED(null, "Audit event only — global shield is off"),
    BYPASS_ACTIVE(null, "Audit event only — endpoint bypass is active"),
    SUCCESS(null, "Request passed all shield checks and was processed normally");

    private final Integer statusCode;
    private final String message;

    ShieldOutcome(Integer statusCode, String message) {
        this.statusCode = statusCode;
        this.message = message;
    }

    public Integer getStatusCode() {
        return statusCode;
    }

    public String getMessage() {
        return message;
    }

    public boolean isError() {
        return statusCode != null;
    }
}
