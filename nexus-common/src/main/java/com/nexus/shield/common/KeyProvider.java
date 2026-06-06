package com.nexus.shield.common;

import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.List;

/**
 * Resolves RSA key pairs used by the shield crypto engine for key encapsulation.
 * Implementations may back this with an in-memory store, HSM, or external KMS.
 * Contract: throw {@link KeyNotFoundException} for an unknown {@code keyId},
 * throw {@link ShieldCryptoException} if the provider is temporarily unavailable.
 */
public interface KeyProvider {

    /**
     * Returns the RSA public key for the given key identifier.
     *
     * @param keyId the key identifier sent in {@code X-Shield-Key-Id}
     * @return the corresponding RSA public key
     * @throws KeyNotFoundException    if no key exists for the given {@code keyId}
     * @throws ShieldCryptoException   if the provider is unavailable
     */
    PublicKey getPublicKey(String keyId);

    /**
     * Returns the RSA private key for the given key identifier.
     *
     * @param keyId the key identifier sent in {@code X-Shield-Key-Id}
     * @return the corresponding RSA private key
     * @throws KeyNotFoundException    if no key exists for the given {@code keyId}
     * @throws ShieldCryptoException   if the provider is unavailable
     */
    PrivateKey getPrivateKey(String keyId);

    /**
     * Returns the identifiers of all currently active keys available for new requests.
     *
     * @return non-null, possibly empty list of active key IDs
     */
    List<String> getActiveKeyIds();

}
