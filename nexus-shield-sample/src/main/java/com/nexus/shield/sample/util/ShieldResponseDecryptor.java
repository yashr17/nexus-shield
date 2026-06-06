package com.nexus.shield.sample.util;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Developer utility for manually decrypting a nexus-shield encrypted response.
 * Accepts a hardcoded base64url-encoded response key, IV, and ciphertext (obtained from
 * a prior {@link ShieldRequestBuilder} run) and prints the plaintext to stdout.
 * Run via {@link #main} during development to inspect encrypted response payloads.
 *
 * <p><strong>Not for production use.</strong> Hardcoded key material must be replaced before any real deployment.
 */
public class ShieldResponseDecryptor {

    public static void main(String[] args) {
        
        String resKey = "bJYhFjiyHw5oXq091EH8KkUgL5gCywRjll3AaxCsdfs";
        String resIv = "sOxtg-2KmdtqF01e";
        String resBody = "W5b1hDLb1VBdmzrM6BZKVcrBwJ0bfQ4AP1iojTvV68w8RN0gO-E-i6zQIefrJnmyZsA2WbMd";

        try {
            byte[] key = Base64.getUrlDecoder().decode(resKey);
            byte[] iv = Base64.getUrlDecoder().decode(resIv);
            byte[] cipher = Base64.getUrlDecoder().decode(resBody);

            byte[] decryptedBytes = aesGcmDecrypt(key, iv, cipher);
            String plainText = new String(decryptedBytes, StandardCharsets.UTF_8);

            System.out.println("Plain text: " + plainText);

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static byte[] aesGcmDecrypt(byte[] key, byte[] iv, byte[] ciphertext) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        return cipher.doFinal(ciphertext);
    }
}
