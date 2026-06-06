package com.nexus.shield.common;

/**
 * HTTP header name and value constants used by the nexus-shield filter chain.
 * All headers are prefixed with {@code X-Shield-}. Algorithm value constants
 * ({@code ALG_VALUE_NS1}, {@code ALG_VALUE_NS2}) are distinct from header name constants
 * and represent the values sent in the {@link #ALG} header.
 */
public final class ShieldHeaders {

    public static final String VERSION = "X-Shield-Version";
    public static final String ALG = "X-Shield-Alg";
    public static final String KEY_ID = "X-Shield-Key-Id";
    public static final String SECRET = "X-Shield-Secret";
    public static final String IV = "X-Shield-IV";
    public static final String SIG = "X-Shield-Sig";
    public static final String ROTATE = "X-Shield-Rotate";
    public static final String CTY = "X-Shield-Content-Type";

    /** Reserved for v2 - replay protection. Not enforced in v1. */
    public static final String NONCE = "X-Shield-Nonce";

    /** Reserved for v3 - zero-knowledge mode flag. Not enforced in v1. */
    public static final String MODE = "X-Shield-Mode";

    /** RSA-OAEP + AES-GCM + HKDF */
    public static final String ALG_VALUE_NS1 = "NS-1";

    /** Reserved for v2 - ECDH. Not enforced in v1. */
    public static final String ALG_VALUE_NS2 = "NS-2";

    public static final String CURRENT_VERSION = "1";

    /** nexus-shield content type */
    public static final String NS_CONTENT_TYPE = "application/vnd.nexus-shield";

    private ShieldHeaders() {
        // Utility class — do not instantiate
    }
}
