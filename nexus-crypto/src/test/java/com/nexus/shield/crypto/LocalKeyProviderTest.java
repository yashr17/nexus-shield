package com.nexus.shield.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.List;

import org.junit.jupiter.api.Test;

public class LocalKeyProviderTest {

    private final LocalKeyProvider provider = new LocalKeyProvider();

    @Test
    public void getActiveKeyIdsReturnsOneId() {
        List<String> keyIds = provider.getActiveKeyIds();

        assertEquals(1, keyIds.size());
    }

    @Test
    public void keyIdHasNsPrefix() {
        String keyId = provider.getActiveKeyIds().get(0);

        assertTrue(keyId.startsWith("ns-"));
    }

    @Test
    public void getPublicKeyReturnsRSAKey() {
        String keyId = provider.getActiveKeyIds().get(0);

        assertNotNull(provider.getPublicKey(keyId));
        assertTrue(provider.getPublicKey(keyId) instanceof RSAPublicKey);
    }

    @Test
    public void getPrivateKeyReturnsRSAKey() {
        String keyId = provider.getActiveKeyIds().get(0);

        assertNotNull(provider.getPrivateKey(keyId));
        assertTrue(provider.getPrivateKey(keyId) instanceof RSAPrivateKey);
    }

    @Test
    public void keyIdIsStableAcrossCalls() {
        List<String> first = provider.getActiveKeyIds();
        List<String> second = provider.getActiveKeyIds();

        assertEquals(first.get(0), second.get(0));
    }

    @Test
    public void publicAndPrivateKeyFormAMatchedPair() {
        String keyId = provider.getActiveKeyIds().get(0);
        RSAPublicKey publicKey = (RSAPublicKey) provider.getPublicKey(keyId);
        RSAPrivateKey privateKey = (RSAPrivateKey) provider.getPrivateKey(keyId);

        assertEquals(publicKey.getModulus(), privateKey.getModulus());
    }
}
