package com.nexus.shield.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.MGF1ParameterSpec;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.nexus.shield.common.ShieldContext;
import com.nexus.shield.common.ShieldCryptoException;

public class ShieldCryptoEngineTest {

    private static PublicKey publicKey;
    private static PrivateKey privateKey;
    private static byte[] masterSecret;
    private static byte[] wrappedMasterSecret;

    @BeforeAll
    public static void initialize() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair keyPair = kpg.generateKeyPair();
        publicKey = keyPair.getPublic();
        privateKey = keyPair.getPrivate();
        masterSecret = new byte[32];
        wrappedMasterSecret = wrapMasterSecret(masterSecret);
    }

    private static byte[] wrapMasterSecret(byte[] masterSecret) throws Exception {
        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, publicKey,
                new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
        return cipher.doFinal(masterSecret);
    }

    @Test
    public void encryptDecryptRoundTrip() {
        ShieldCryptoEngine engine = new ShieldCryptoEngine();
        ShieldContext context = new ShieldContext();
        engine.deriveSessionKeys(wrappedMasterSecret, privateKey, context);
        byte[] key = context.getRequestKey();
        byte[] iv = new byte[12];
        String plaintext = "Hello, Nexus Shield!";
        byte[] ciphertext = engine.encrypt(plaintext.getBytes(), key, iv);
        byte[] decrypted = engine.decrypt(ciphertext, key, iv);
        assertEquals(plaintext, new String(decrypted));

    }

    @Test
    public void deriveSessionKeysIsDeterministic() {
        ShieldCryptoEngine engine = new ShieldCryptoEngine();
        ShieldContext context1 = new ShieldContext();
        ShieldContext context2 = new ShieldContext();
        engine.deriveSessionKeys(wrappedMasterSecret, privateKey, context1);
        engine.deriveSessionKeys(wrappedMasterSecret, privateKey, context2);
        assertArrayEquals(context1.getRequestKey(), context2.getRequestKey());
        assertArrayEquals(context1.getResponseKey(), context2.getResponseKey());
    }

    @Test
    public void tamperedCiphertextThrows() {
        ShieldCryptoEngine engine = new ShieldCryptoEngine();
        ShieldContext context = new ShieldContext();
        engine.deriveSessionKeys(wrappedMasterSecret, privateKey, context);
        String plaintext = "Hello, Nexus Shield!";
        byte[] cipherText = engine.encrypt(plaintext.getBytes(), context.getRequestKey(), new byte[12]);
        cipherText[0] ^= 0xFF; // Tamper with the ciphertext
        assertThrows(ShieldCryptoException.class, () -> {
            engine.decrypt(cipherText, context.getRequestKey(), new byte[12]);
        });
    }

    @Test
    public void requestKeyAndResponseKeyAreDifferent() {
        ShieldCryptoEngine engine = new ShieldCryptoEngine();
        ShieldContext context = new ShieldContext();
        engine.deriveSessionKeys(wrappedMasterSecret, privateKey, context);
        byte[] requestKey = context.getRequestKey();
        byte[] responseKey = context.getResponseKey();
        assertFalse(Arrays.equals(requestKey, responseKey));
    }

    @Test
    public void decryptWithWrongKey() {
        ShieldCryptoEngine engine = new ShieldCryptoEngine();
        ShieldContext context = new ShieldContext();
        engine.deriveSessionKeys(wrappedMasterSecret, privateKey, context);
        String plaintext = "Hello, Nexus Shield!";
        byte[] iv = new byte[12];
        byte[] cipherText = engine.encrypt(plaintext.getBytes(), context.getRequestKey(), iv);
        assertThrows(ShieldCryptoException.class, () -> {
            engine.decrypt(cipherText, context.getResponseKey(), iv);
        });
    }

    @Test
    public void deriveSessionKeysWithWrongRSAPrivateKey() throws Exception{
        ShieldCryptoEngine engine = new ShieldCryptoEngine();
        KeyPairGenerator localKeyPairGenerator = KeyPairGenerator.getInstance("RSA");
        localKeyPairGenerator.initialize(2048);
        KeyPair localKeyPair = localKeyPairGenerator.generateKeyPair();
        assertThrows(ShieldCryptoException.class, () -> {
            engine.deriveSessionKeys(wrappedMasterSecret, localKeyPair.getPrivate(), new ShieldContext());
        });
    }

    @Test
    public void singleBitFlipInGCMAuthTag() {
        ShieldCryptoEngine engine = new ShieldCryptoEngine();
        ShieldContext context = new ShieldContext();
        engine.deriveSessionKeys(wrappedMasterSecret, privateKey, context);
        String plaintext = "Hello, Nexus Shield!";
        byte[] iv = new byte[12];
        byte[] cipherText = engine.encrypt(plaintext.getBytes(), context.getRequestKey(), iv);
        cipherText[cipherText.length - 1] ^= 0xFF;
        assertThrows(ShieldCryptoException.class, () -> {
            engine.decrypt(cipherText, context.getRequestKey(), iv);
        });
    }
}
